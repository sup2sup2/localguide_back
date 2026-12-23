package com.masil.chat;

import static com.masil.chat.ChatFixtures.request;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import com.masil.auth.dto.Session;
import com.masil.auth.service.AuthService;
import com.masil.chat.dto.ChatDirectRoomRequest;
import com.masil.chat.dto.ChatMessageSendRequest;
import com.masil.chat.service.ChatMessageService;
import com.masil.chat.service.ChatRoomService;
import com.masil.chat.support.ChatSessionRegistry;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.global.security.JwtTokens;
import com.masil.user.service.UserService;

/**
 * 채팅 WebSocket 연결의 수명(로그아웃, CONNECT 반복)과 받은 메시지를 처리하는 스레드를 실제 서버로 확인합니다.
 * 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties =
        "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=")
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
class ChatConnectionTest {
    private static final long WAIT_SECONDS = 10;
    private static final int POLICY_VIOLATION = 1008;

    @LocalServerPort
    int port;

    @Autowired
    UserService users;

    @Autowired
    AuthService sessions;

    @Autowired
    JwtTokens tokens;

    @Autowired
    ChatRoomService rooms;

    @Autowired
    ChatMessageService messages;

    @Autowired
    TransactionTemplate transactions;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    @Qualifier("clientInboundChannelExecutor")
    Executor inbound;

    @Autowired
    @Qualifier("clientOutboundChannelExecutor")
    Executor outbound;

    @Autowired
    ChatSessionRegistry registry;

    @Autowired
    SimpMessagingTemplate messaging;

    private final HttpClient http = HttpClient.newHttpClient();
    private final List<Long> userIds = new ArrayList<>();
    private final List<Long> recruitIds = new ArrayList<>();
    private final List<Connection> connections = Collections.synchronizedList(new ArrayList<>());

    @AfterEach
    void cleanUp() {
        connections.forEach(connection -> connection.socket.abort());
        ChatFixtures.deleteRecruits(jdbc, recruitIds);
        userIds.forEach(id -> jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", id).update());
    }

    // ---- 로그아웃 ----

    /** 로그아웃한 로그인의 연결만 끊습니다. 다른 기기, 같은 브라우저의 다른 계정, 예전 토큰의 연결은 그대로입니다. */
    @Test
    void logoutClosesOnlyTheConnectionsOfThatLogin() throws Exception {
        long userId = newUser("로그아웃");
        long otherId = newUser("다른계정");
        Session login = sessions.open(userId);
        Session refreshed = sessions.rotate(login.getRefreshToken());
        Connection tab = connected(login.getAccessToken());
        Connection refreshedTab = connected(refreshed.getAccessToken());
        Connection otherDevice = connected(sessions.open(userId).getAccessToken());
        Connection otherAccount = connected(sessions.open(otherId).getAccessToken());
        // 로그인 번호를 넣기 전에 발급한 토큰입니다.
        String oldToken = tokens.access(userId, Instant.now()).getTokenValue();
        Connection old = connected(oldToken);

        sessions.logout(refreshed.getRefreshToken(), null);

        // 화면은 1008이면 토큰을 한 번 갱신해 보고, 401이라 거기서 멈춥니다(localguide_front/src/api/stomp.js).
        assertThat(tab.closed.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(POLICY_VIOLATION);
        assertThat(refreshedTab.closed.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(POLICY_VIOLATION);
        // 남은 액세스 토큰으로 다시 연결할 수 없습니다.
        assertThat(open(refreshed.getAccessToken()).frame()).startsWith("ERROR").contains("message:UNAUTHORIZED");
        connected(oldToken);
        Thread.sleep(300);
        for (Connection kept : List.of(otherDevice, otherAccount, old)) {
            assertThat(kept.closed).isNotDone();
            assertThat(kept.receipt()).startsWith("RECEIPT");
        }
    }

    /** 로그아웃과 새 연결이 겹쳐도 로그아웃한 뒤에 살아 있는 연결이 없습니다. */
    @Test
    void connectionOpenedDuringLogoutDoesNotSurvive() throws Exception {
        long userId = newUser("겹침");
        for (int round = 0; round < 20; round++) {
            Session login = sessions.open(userId);
            CountDownLatch start = new CountDownLatch(1);
            var connecting = new ArrayList<CompletableFuture<Connection>>();
            for (int i = 0; i < 4; i++) {
                connecting.add(CompletableFuture.supplyAsync(() -> {
                    awaitLatch(start);
                    return open(login.getAccessToken());
                }));
            }
            start.countDown();
            Thread.sleep(round % 5 * 3L);
            sessions.logout(login.getRefreshToken(), null);
            for (var future : connecting) {
                future.get(WAIT_SECONDS, TimeUnit.SECONDS).closed.get(WAIT_SECONDS, TimeUnit.SECONDS);
            }
        }
    }

    // ---- Refresh Token 재사용 ----

    /** 유예 안에 다시 보낸 토큰은 정상이라 연결을 두고, 유예가 지난 재사용은 그 로그인의 연결만 끊습니다. */
    @Test
    void tokenReuseClosesOnlyTheConnectionsOfThatLogin() throws Exception {
        long userId = newUser("재사용");
        Session login = sessions.open(userId);
        Connection tab = connected(login.getAccessToken());
        Connection otherDevice = connected(sessions.open(userId).getAccessToken());
        Connection otherAccount = connected(sessions.open(newUser("다른계정")).getAccessToken());

        sessions.rotate(login.getRefreshToken());
        Session resent = sessions.rotate(login.getRefreshToken());
        Connection resentTab = connected(resent.getAccessToken());
        Thread.sleep(300);
        assertThat(tab.closed).isNotDone();
        assertThat(resentTab.closed).isNotDone();

        jdbc.sql("UPDATE refresh_tokens SET rotated_at = rotated_at - INTERVAL 11 SECOND WHERE user_id = :id")
                .param("id", userId).update();
        // 같은 요청이 겹쳐 와도 모두 같은 답을 받습니다.
        var reuses = new ArrayList<CompletableFuture<ErrorCode>>();
        for (int i = 0; i < 4; i++) {
            reuses.add(CompletableFuture.supplyAsync(() -> {
                try {
                    sessions.rotate(login.getRefreshToken());
                    return null;
                } catch (BusinessException ex) {
                    return ex.getErrorCode();
                }
            }));
        }
        for (var reuse : reuses) {
            assertThat(reuse.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(ErrorCode.REFRESH_TOKEN_REUSED);
        }

        assertThat(tab.closed.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(POLICY_VIOLATION);
        assertThat(resentTab.closed.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(POLICY_VIOLATION);
        assertThat(open(resent.getAccessToken()).frame()).startsWith("ERROR").contains("message:UNAUTHORIZED");
        Thread.sleep(300);
        for (Connection kept : List.of(otherDevice, otherAccount)) {
            assertThat(kept.closed).isNotDone();
            assertThat(kept.receipt()).startsWith("RECEIPT");
        }
    }

    // ---- CONNECT 반복 ----

    /** 두 번째 CONNECT는 Spring이 채널에 넣기 전에 거부하므로 만료 예약과 방 권한이 쌓이지 않습니다. 그 동작을 지킵니다. */
    @Test
    void secondConnectOnTheSameConnectionIsRejected() throws Exception {
        String token = sessions.open(newUser("두번연결")).getAccessToken();
        for (String command : List.of("CONNECT", "STOMP")) {
            Connection connection = connected(token);

            connection.sendConnect(command, token);

            assertThat(connection.frame()).startsWith("ERROR").contains("message:INVALID_REQUEST");
            connection.closed.get(WAIT_SECONDS, TimeUnit.SECONDS);
        }
    }

    // ---- 받은 메시지를 처리하는 스레드 ----

    @Test
    void inboundChannelUsesFourThreads() {
        assertThat(inbound).isInstanceOfSatisfying(ThreadPoolTaskExecutor.class, executor -> {
            assertThat(executor.getThreadNamePrefix()).isEqualTo("clientInboundChannel-");
            assertThat(executor.getCorePoolSize()).isEqualTo(4);
        });
    }

    /** 읽지 않는 연결은 스레드를 하나씩 잡으므로, 내보내는 스레드는 CPU 수와 상관없이 넉넉히 둡니다. */
    @Test
    void outboundChannelDoesNotDependOnTheCpuCount() {
        assertThat(outbound).isInstanceOfSatisfying(ThreadPoolTaskExecutor.class, executor -> {
            assertThat(executor.getThreadNamePrefix()).isEqualTo("clientOutboundChannel-");
            assertThat(executor.getCorePoolSize()).isEqualTo(64);
        });
    }

    /** 읽지 않는 연결은 톰캣 기본값 20초가 아니라 5초쯤 뒤에 끊고, 그동안에도 읽는 연결은 받습니다. */
    @Test
    void connectionThatStopsReadingIsDroppedSoon() throws Exception {
        long senderId = newUser("보냄이");
        long guideId = newUser("안읽음");
        long room = openRoom(senderId, guideId);
        String token = sessions.open(guideId).getAccessToken();
        String subscribe = "SUBSCRIBE\nid:r\ndestination:/sub/chat/rooms/" + room + "\n\n\0";
        Connection reading = connected(token);
        reading.write(subscribe);
        List<Connection> stuck = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            Connection connection = new Connection();
            connection.reads = false;
            connections.add(connection);
            connection.socket = http.newWebSocketBuilder().subprotocols("v12.stomp")
                    .buildAsync(URI.create("ws://127.0.0.1:" + port + "/ws-stomp"), connection).join();
            connection.sendConnect("CONNECT", token);
            Thread.sleep(200);
            connection.write(subscribe);
            stuck.add(connection);
        }
        Thread.sleep(500);
        var open = (Map<?, ?>) ReflectionTestUtils.getField(registry, "sessions");
        int before = open.size();

        long startedAt = System.nanoTime();
        messaging.convertAndSend("/sub/chat/rooms/" + room, "x".repeat(20_000_000));
        messages.send(senderId, text(room, "막히지 않는 글"));

        assertThat(reading.closed).isNotDone();
        Awaitility.await().atMost(Duration.ofSeconds(4)).until(() -> reading.frames.stream()
                .anyMatch(frame -> frame.contains("막히지 않는 글")));
        Awaitility.await().atMost(Duration.ofSeconds(10)).until(() -> open.size() == before - stuck.size());
        assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isBetween(Duration.ofSeconds(3),
                Duration.ofSeconds(10));
    }

    /**
     * 한 방이 잠겨 그 방의 전송이 밀려도, 처리 스레드가 모두 잠금을 기다리지만 않으면 다른 방은 바로 보내집니다. 모두 기다리게 돼도
     * DB 연결은 남아 REST 조회와 저장은 계속됩니다.
     */
    @Test
    void lockedRoomLeavesOtherWorkRunning() throws Exception {
        long senderId = newUser("보냄이");
        long guideId = newUser("받음이");
        long lockedRoom = openRoom(senderId, guideId);
        long otherRoom = openRoom(senderId, guideId);
        Connection connection = connected(sessions.open(senderId).getAccessToken());
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        var holder = CompletableFuture.runAsync(() -> transactions.executeWithoutResult(status -> {
            jdbc.sql("SELECT room_id FROM chat_rooms WHERE room_id = :id FOR UPDATE").param("id", lockedRoom)
                    .query(Long.class).single();
            locked.countDown();
            awaitLatch(release);
        }));
        try {
            awaitLatch(locked);
            for (int i = 0; i < 3; i++) {
                connection.sendText(lockedRoom, "밀린 글");
            }
            connection.sendText(otherRoom, "다른 방 글");
            Awaitility.await().atMost(Duration.ofSeconds(3)).until(() -> texts(otherRoom) == 1);
            assertThat(texts(lockedRoom)).isZero();

            for (int i = 0; i < 30; i++) {
                connection.sendText(lockedRoom, "더 밀린 글");
            }
            Thread.sleep(500);
            long startedAt = System.nanoTime();
            assertThat(rooms.getMyRooms(guideId)).hasSize(2);
            messages.send(guideId, text(otherRoom, "서비스로 바로 보냄"));
            assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isLessThan(Duration.ofSeconds(2));
        } finally {
            release.countDown();
        }
        holder.get(WAIT_SECONDS, TimeUnit.SECONDS);
        Awaitility.await().atMost(Duration.ofSeconds(WAIT_SECONDS)).until(() -> texts(lockedRoom) == 33);
    }

    // ---- helpers ----

    private long newUser(String nickname) {
        LocalDateTime now = LocalDateTime.now();
        long id = users.signUp("google", UUID.randomUUID().toString(), nickname, now, now).getUserId();
        userIds.add(id);
        return id;
    }

    private long openRoom(long userId, long guideId) {
        long recruitId = ChatFixtures.insertRecruit(jdbc, guideId, "채팅 연결 모집");
        recruitIds.add(recruitId);
        return Long.parseLong(rooms.openDirectRoom(userId, request("{\"targetUserId\":" + guideId
                + ",\"recruitId\":" + recruitId + "}", ChatDirectRoomRequest.class)).getRoomId());
    }

    private static ChatMessageSendRequest text(long roomId, String content) {
        return request("{\"roomId\":" + roomId + ",\"messageType\":\"TEXT\",\"content\":\"" + content + "\"}",
                ChatMessageSendRequest.class);
    }

    private long texts(long roomId) {
        return jdbc.sql("SELECT COUNT(*) FROM chat_messages WHERE message_type = 'TEXT' AND room_id = :id")
                .param("id", roomId).query(Long.class).single();
    }

    private Connection open(String token) {
        Connection connection = new Connection();
        connections.add(connection);
        connection.socket = http.newWebSocketBuilder().subprotocols("v12.stomp")
                .buildAsync(URI.create("ws://127.0.0.1:" + port + "/ws-stomp"), connection).join();
        connection.sendConnect("CONNECT", token);
        return connection;
    }

    private Connection connected(String token) throws InterruptedException {
        Connection connection = open(token);
        assertThat(connection.frame()).startsWith("CONNECTED");
        return connection;
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            if (!latch.await(WAIT_SECONDS * 3, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Latch timed out");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    /** 닫힘 코드까지 보는 STOMP 연결입니다. */
    private static final class Connection implements WebSocket.Listener {
        private final BlockingQueue<String> frames = new LinkedBlockingQueue<>();
        /** 닫힘 코드입니다. 닫힘 신호 없이 끊기면 -1입니다. */
        private final CompletableFuture<Integer> closed = new CompletableFuture<>();
        private volatile WebSocket socket;
        private volatile boolean reads = true;

        @Override
        public void onOpen(WebSocket ws) {
            if (reads) {
                ws.request(1);
            }
        }

        void sendConnect(String command, String token) {
            write(command + "\naccept-version:1.2\nAuthorization:Bearer " + token + "\n\n\0");
        }

        void sendText(long roomId, String content) {
            write("SEND\ndestination:/pub/chat/messages\ncontent-type:application/json\n\n{\"roomId\":" + roomId
                    + ",\"messageType\":\"TEXT\",\"content\":\"" + content + "\"}\0");
        }

        /** 구독을 보내고 답(RECEIPT)을 받습니다. 서버가 이 연결을 계속 받아 주는지 봅니다. */
        String receipt() throws InterruptedException {
            write("SUBSCRIBE\nid:e\ndestination:/user/queue/errors\n\n\0");
            write("DISCONNECT\nreceipt:bye\n\n\0");
            return frame();
        }

        String frame() throws InterruptedException {
            String frame = frames.poll(WAIT_SECONDS, TimeUnit.SECONDS);
            assertThat(frame).as("STOMP frame").isNotNull();
            return frame;
        }

        private void write(String frame) {
            try {
                socket.sendText(frame, true).join();
            } catch (RuntimeException ex) {
                // 서버가 먼저 닫았습니다. 닫힘은 closed로 확인합니다.
            }
        }

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            frames.add(data.toString());
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int status, String reason) {
            closed.complete(status);
            return null;
        }

        @Override
        public void onError(WebSocket ws, Throwable error) {
            closed.complete(-1);
        }
    }
}
