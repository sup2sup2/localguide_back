package com.masil.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Type;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.converter.MessageConverter;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import com.masil.auth.service.AuthService;
import com.masil.chat.service.ChatRoomCommandService;
import com.masil.chat.service.ChatWithdrawalService;
import com.masil.file.ImageSamples;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.global.security.JwtTokens;
import com.masil.user.service.UserService;
import com.masil.user.support.UsageLimitKeys;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * 채팅 REST·STOMP와 채팅 첨부 다운로드 권한을 실제 서버·MySQL로 돌려 봅니다.
 * 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다. 대화 요약은 실제 AI 대신 이 클래스가 띄운 가짜 서버에 보냅니다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties =
        "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=")
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
class ChatApiTest {
    private static final Path UPLOAD_DIR = createUploadDir();
    private static final long WAIT_SECONDS = 10;
    private static final BlockingQueue<String> AI_REQUESTS = new LinkedBlockingQueue<>();
    private static final HttpServer AI = startAi();
    private static volatile String aiAnswer = "";
    private static volatile Runnable whileAiAnswers = () -> { };

    @LocalServerPort
    int port;

    @Autowired
    UserService users;

    @Autowired
    UsageLimitKeys limitKeys;

    @Autowired
    AuthService sessions;

    @Autowired
    JwtTokens tokens;

    @Autowired
    ChatRoomCommandService commands;

    @Autowired
    ChatWithdrawalService withdrawal;

    @Autowired
    TransactionTemplate transactions;

    @Autowired
    SimpUserRegistry userRegistry;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    ObjectMapper json;

    private final HttpClient http = HttpClient.newHttpClient();
    private final List<Long> userIds = new ArrayList<>();
    private final List<Long> fileIds = new ArrayList<>();
    private final List<Long> recruitIds = new ArrayList<>();
    private final List<StompSession> stompSessions = new ArrayList<>();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("masil.file.upload-dir", UPLOAD_DIR::toString);
        // .env의 실제 키와 주소보다 우선합니다.
        registry.add("masil.claude.api-key", () -> "test-key");
        registry.add("masil.claude.base-url", () -> "http://127.0.0.1:" + AI.getAddress().getPort());
    }

    @AfterEach
    void cleanUp() {
        whileAiAnswers = () -> { };
        stompSessions.stream().filter(StompSession::isConnected).forEach(StompSession::disconnect);
        // 방은 회원을 지워도·모두 나가도 남으므로 먼저 지웁니다(참여자·메시지는 CASCADE).
        List<Long> ids = userIds.isEmpty() ? List.of(-1L) : userIds;
        jdbc.sql("DELETE FROM chat_rooms WHERE user_low_id IN (:ids) OR user_high_id IN (:ids)").param("ids", ids)
                .update();
        jdbc.sql("""
                DELETE FROM chat_rooms
                WHERE room_id IN (SELECT room_id FROM (SELECT DISTINCT room_id FROM chat_participants
                                                       WHERE user_id IN (:ids)) t)
                """).param("ids", ids).update();
        ChatFixtures.deleteRecruits(jdbc, recruitIds);
        fileIds.forEach(id -> jdbc.sql("DELETE FROM files WHERE file_id = :id").param("id", id).update());
        userIds.forEach(id -> jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", id).update());
    }

    @AfterAll
    static void stopAiAndRemoveUploadDir() throws IOException {
        AI.stop(0);
        try (var paths = Files.walk(UPLOAD_DIR)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    // ---- REST ----

    @Test
    void directRoomMessagesUnreadReadAndLeaveFlow() throws Exception {
        long guideId = newUser("가이드");
        long travelerId = newUser("여행자");
        String guide = token(guideId);
        String traveler = token(travelerId);

        long recruitId = newRecruit(guideId);
        String open = "{\"targetUserId\":" + guideId + ",\"recruitId\":" + recruitId + "}";

        JsonNode room = data(send("POST", "/api/v1/chat/rooms/direct", traveler,
                "{\"targetUserId\":\"" + guideId + "\",\"recruitId\":\"" + recruitId + "\"}"));
        String roomId = room.path("roomId").asString();
        assertThat(room.path("roomType").asString()).isEqualTo("DIRECT");
        assertThat(room.path("title").isNull()).isTrue();
        assertThat(room.path("readOnly").asBoolean()).isFalse();
        assertThat(room.path("otherUser").path("userId").asString()).isEqualTo(Long.toString(guideId));
        assertThat(room.path("unreadCount").asLong()).isZero();
        assertThat(room.path("lastMessage").isNull()).isTrue();

        // 같은 요청을 다시 보내도 같은 방입니다. recruitId가 다르면 다른 방입니다.
        assertThat(data(send("POST", "/api/v1/chat/rooms/direct", traveler, open)).path("roomId").asString())
                .isEqualTo(roomId);
        String recruitRoomId = data(send("POST", "/api/v1/chat/rooms/direct", traveler,
                "{\"targetUserId\":" + guideId + ",\"recruitId\":" + newRecruit(guideId) + "}")).path("roomId")
                .asString();
        assertThat(recruitRoomId).isNotEqualTo(roomId);

        long first = commands.sendSystemMessage(Long.parseLong(roomId), "안내 메시지");
        long second = insertText(Long.parseLong(roomId), guideId, "안녕하세요");
        long third = insertText(Long.parseLong(roomId), travelerId, "반가워요");

        // 여행자 기준: 시스템 1 + 가이드 1 = 미읽음 2(내 메시지 제외), 최근 활동 방이 먼저
        JsonNode rooms = data(send("GET", "/api/v1/chat/rooms", traveler, null));
        assertThat(rooms.size()).isEqualTo(2);
        assertThat(rooms.path(0).path("roomId").asString()).isEqualTo(roomId);
        assertThat(rooms.path(0).path("unreadCount").asLong()).isEqualTo(2);
        assertThat(rooms.path(0).path("lastMessage").path("preview").asString()).isEqualTo("반가워요");
        assertThat(rooms.path(0).path("lastMessage").path("senderNickname").asString()).startsWith("여행자");

        // 이력: 최신순 커서 페이지
        JsonNode page = data(send("GET", "/api/v1/chat/rooms/" + roomId + "/messages?size=2", traveler, null));
        assertThat(page.path("messages").size()).isEqualTo(2);
        assertThat(page.path("messages").path(0).path("messageId").asString()).isEqualTo(Long.toString(third));
        assertThat(page.path("hasNext").asBoolean()).isTrue();
        JsonNode next = data(send("GET", "/api/v1/chat/rooms/" + roomId + "/messages?size=2&cursor="
                + page.path("nextCursor").asString(), traveler, null));
        assertThat(next.path("messages").size()).isEqualTo(1);
        assertThat(next.path("messages").path(0).path("messageType").asString()).isEqualTo("SYSTEM");
        assertThat(next.path("messages").path(0).path("senderNickname").isNull()).isTrue();
        assertThat(next.path("hasNext").asBoolean()).isFalse();

        // 읽음은 앞으로만 움직입니다.
        JsonNode read = data(send("PATCH", "/api/v1/chat/rooms/" + roomId + "/read", traveler,
                "{\"lastReadMessageId\":\"" + second + "\"}"));
        assertThat(read.path("unreadCount").asLong()).isZero();
        assertThat(read.path("lastReadMessageId").asString()).isEqualTo(Long.toString(second));
        assertThat(data(send("PATCH", "/api/v1/chat/rooms/" + roomId + "/read", traveler,
                "{\"lastReadMessageId\":" + first + "}")).path("lastReadMessageId").asString())
                .isEqualTo(Long.toString(second));
        assertThat(data(send("GET", "/api/v1/chat/rooms", guide, null)).path(0).path("unreadCount").asLong())
                .isEqualTo(2);

        // 오류
        String stranger = token(newUser("구경꾼"));
        assertError(send("GET", "/api/v1/chat/rooms/" + roomId + "/messages", stranger, null), 404, "NOT_FOUND");
        assertError(send("PATCH", "/api/v1/chat/rooms/" + roomId + "/read", stranger,
                "{\"lastReadMessageId\":" + first + "}"), 404, "NOT_FOUND");
        assertError(send("DELETE", "/api/v1/chat/rooms/" + roomId + "/leave", stranger, null), 404, "NOT_FOUND");
        assertError(send("GET", "/api/v1/chat/rooms/999999999999/messages", traveler, null), 404, "NOT_FOUND");
        assertError(send("GET", "/api/v1/chat/rooms/" + roomId + "/messages?size=101", traveler, null),
                400, "INVALID_REQUEST");
        assertError(send("GET", "/api/v1/chat/rooms/abc/messages", traveler, null), 400, "INVALID_REQUEST");
        assertError(send("PATCH", "/api/v1/chat/rooms/" + recruitRoomId + "/read", traveler,
                "{\"lastReadMessageId\":" + first + "}"), 400, "INVALID_REQUEST");
        assertError(send("POST", "/api/v1/chat/rooms/direct", guide, open), 400, "INVALID_REQUEST");
        assertError(send("POST", "/api/v1/chat/rooms/direct", traveler, "{\"targetUserId\":" + guideId + "}"),
                400, "INVALID_REQUEST");
        assertError(send("POST", "/api/v1/chat/rooms/direct", traveler, ""), 400, "INVALID_REQUEST");
        assertError(send("GET", "/api/v1/chat/rooms", null, null), 401, "UNAUTHORIZED");

        // 1:1 방은 나가도 상대가 남아 있으면 유지되고, 다시 열면 다시 참여합니다.
        // 나가면 LEAVE 안내가 남지만 상대의 미읽음 수와 목록의 마지막 메시지는 바뀌지 않습니다.
        data(send("DELETE", "/api/v1/chat/rooms/" + roomId + "/leave", traveler, null));
        assertThat(count("SELECT COUNT(*) FROM chat_participants WHERE room_id = " + roomId)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM chat_messages WHERE room_id = " + roomId)).isEqualTo(4);
        assertThat(count("SELECT COUNT(*) FROM chat_messages WHERE room_id = " + roomId
                + " AND message_type = 'LEAVE' AND sender_id IS NULL AND content LIKE '여행자%님이 나갔습니다.'"))
                .isEqualTo(1);
        JsonNode guideRoom = data(send("GET", "/api/v1/chat/rooms", guide, null)).path(0);
        assertThat(guideRoom.path("roomId").asString()).isEqualTo(roomId);
        assertThat(guideRoom.path("unreadCount").asLong()).isEqualTo(2);
        assertThat(guideRoom.path("lastMessage").path("preview").asString()).isEqualTo("반가워요");
        JsonNode guideHistory = data(send("GET", "/api/v1/chat/rooms/" + roomId + "/messages", guide, null));
        assertThat(guideHistory.path("messages").path(0).path("messageType").asString()).isEqualTo("SYSTEM");
        assertThat(guideHistory.path("messages").path(0).path("content").asString()).endsWith("님이 나갔습니다.");
        assertError(send("GET", "/api/v1/chat/rooms/" + roomId + "/messages", traveler, null), 404, "NOT_FOUND");
        JsonNode rejoined = data(send("POST", "/api/v1/chat/rooms/direct", traveler, open));
        assertThat(rejoined.path("roomId").asString()).isEqualTo(roomId);
        // 다시 들어오기 전 메시지는 미읽음으로 세지 않습니다.
        assertThat(rejoined.path("unreadCount").asLong()).isZero();
    }

    /** AI 횟수는 회원 번호가 아니라 소셜 계정으로 세므로, 탈퇴하고 다시 가입해도 이어집니다. */
    @Test
    void rejoiningKeepsTheUsageLimitKey() {
        LocalDateTime now = LocalDateTime.now();
        String account = UUID.randomUUID().toString();
        long firstId = users.signUp("google", account, "재가입", now, now).getUserId();
        userIds.add(firstId);
        String key = limitKeys.of(firstId);
        users.withdraw(firstId);
        long secondId = users.signUp("google", account, "재가입", now, now).getUserId();
        userIds.add(secondId);

        assertThat(secondId).isNotEqualTo(firstId);
        assertThat(limitKeys.of(secondId)).isEqualTo(key).isNotEqualTo(limitKeys.of(newUser("다른회원")));
    }

    @Test
    void summarizesTheRoomForParticipantsWithoutSendingNicknames() throws Exception {
        long ownerId = newUser("요약모임장");
        long memberId = newUser("요약모임원");
        String owner = token(ownerId);
        long roomId = commands.createGroupRoom(newRecruit(ownerId), "요약 모임", ownerId);
        commands.addParticipant(roomId, memberId);
        String path = "/api/v1/chat/rooms/" + roomId + "/summary";
        AI_REQUESTS.clear();

        assertThat(send("GET", path + "/usage", owner, null).body())
                .contains("\"data\":{\"dailyLimit\":10,\"remaining\":10,\"status\":\"AVAILABLE\"}");

        // 시스템 메시지와 사진만 있으면 AI를 부르지 않습니다.
        commands.sendSystemMessage(roomId, "모임 안내");
        insertMessage(roomId, memberId, "IMAGE", null, uploadChatFile(token(memberId), "secret-name.png"));
        JsonNode empty = data(send("POST", path, owner, null));
        assertThat(empty.path("summary").isNull()).isTrue();
        assertThat(empty.path("decisions").size()).isZero();
        assertThat(empty.path("messageCount").asInt()).isZero();
        assertUsage(empty.path("usage"), 10, "AVAILABLE");
        assertThat(AI_REQUESTS).isEmpty();

        insertText(roomId, ownerId, "내일 10시 광화문이에요");
        aiAnswer = """
                {"summary":"참여자2님이 약속을 알렸어요.","decisions":["10시 광화문"],"openQuestions":["참여자1님은 오나요?"]}""";
        String ownerName = nickname(ownerId);
        JsonNode summary = data(send("POST", path, owner, null));
        assertThat(summary.path("summary").asString()).isEqualTo(ownerName + "님이 약속을 알렸어요.");
        assertThat(summary.path("decisions").path(0).asString()).isEqualTo("10시 광화문");
        assertThat(summary.path("openQuestions").path(0).asString()).isEqualTo(nickname(memberId) + "님은 오나요?");
        assertThat(summary.path("messageCount").asInt()).isEqualTo(2);
        assertThat(summary.path("hasOlder").isBoolean()).isTrue();
        assertThat(summary.path("hasOlder").asBoolean()).isFalse();
        assertThat(summary.path("createdAt").asString()).matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}");
        assertThat(summary.path("reused").isBoolean()).isTrue();
        assertThat(summary.path("reused").asBoolean()).isFalse();
        assertUsage(summary.path("usage"), 9, "AVAILABLE");
        assertThat(AI_REQUESTS.poll()).contains("참여자1: [사진]", "참여자2: 내일 10시 광화문이에요")
                .doesNotContain(ownerName, nickname(memberId), "secret-name", "모임 안내");

        // 다른 참여자가 요청해도 대화가 그대로면 AI를 다시 부르지 않습니다.
        JsonNode reused = data(send("POST", path, token(memberId), null));
        assertThat(reused.path("reused").asBoolean()).isTrue();
        assertUsage(reused.path("usage"), 10, "AVAILABLE");
        for (String field : List.of("summary", "decisions", "openQuestions", "messageCount", "hasOlder", "createdAt")) {
            assertThat(reused.path(field)).isEqualTo(summary.path(field));
        }
        assertThat(AI_REQUESTS).isEmpty();

        assertError(send("POST", path, token(newUser("구경꾼")), null), 404, "NOT_FOUND");
        assertError(send("POST", "/api/v1/chat/rooms/999999999999/summary", owner, null), 404, "NOT_FOUND");
        assertError(send("POST", path, null, null), 401, "UNAUTHORIZED");
        assertError(send("GET", path + "/usage", token(newUser("구경꾼둘")), null), 404, "NOT_FOUND");
        assertError(send("GET", "/api/v1/chat/rooms/999999999999/summary/usage", owner, null), 404, "NOT_FOUND");
        assertError(send("GET", path + "/usage", null, null), 401, "UNAUTHORIZED");
        assertThat(AI_REQUESTS).isEmpty();

        insertText(roomId, ownerId, "준비물은 없어요");
        aiAnswer = "요약할 수 없어요";
        assertError(send("POST", path, owner, null), 503, "CHAT_SUMMARY_UNAVAILABLE");
        assertUsage(data(send("GET", path + "/usage", owner, null)), 8, "AVAILABLE");

        // 답을 기다리는 동안 방을 나가면 볼 수 없습니다.
        aiAnswer = "{\"summary\":\"요약\",\"decisions\":[],\"openQuestions\":[]}";
        whileAiAnswers = () -> commands.leaveGroupRoom(recruitIds.getLast(), memberId);
        assertError(send("POST", path, token(memberId), null), 404, "NOT_FOUND");
    }

    @Test
    void theDailySummaryLimitSurvivesRejoiningAndKeepsTheLastSummary() throws Exception {
        LocalDateTime now = LocalDateTime.now();
        String account = UUID.randomUUID().toString();
        long ownerId = newUser("한도모임장");
        long memberId = users.signUp("google", account, "한도회원", now, now).getUserId();
        userIds.add(memberId);
        long roomId = commands.createGroupRoom(newRecruit(ownerId), "한도 모임", ownerId);
        commands.addParticipant(roomId, memberId);
        String path = "/api/v1/chat/rooms/" + roomId + "/summary";
        String member = token(memberId);
        aiAnswer = "{\"summary\":\"요약\",\"decisions\":[],\"openQuestions\":[]}";
        whileAiAnswers = () -> { };
        for (int left = 9; left >= 0; left--) {
            insertText(roomId, ownerId, "새 글 " + left);
            assertUsage(data(send("POST", path, member, null)).path("usage"), left, left > 0 ? "AVAILABLE" : "USER_LIMIT");
        }
        assertThat(data(send("POST", path, member, null)).path("reused").asBoolean()).isTrue();
        insertText(roomId, ownerId, "마지막 글");
        assertError(send("POST", path, member, null), 429, "CHAT_SUMMARY_LIMITED");
        assertUsage(data(send("GET", path + "/usage", member, null)), 0, "USER_LIMIT");
        assertUsage(data(send("GET", path + "/usage", token(ownerId), null)), 10, "AVAILABLE");

        users.withdraw(memberId);
        long rejoinedId = users.signUp("google", account, "한도회원", now, now).getUserId();
        userIds.add(rejoinedId);
        commands.addParticipant(roomId, rejoinedId);
        assertUsage(data(send("GET", path + "/usage", token(rejoinedId), null)), 0, "USER_LIMIT");
        AI_REQUESTS.clear();
    }

    /** 1:1 방은 그 모집 글의 가이드에게만 엽니다. 있는 회원과 없는 회원의 오류가 같아 회원 ID를 알아낼 수 없습니다. */
    @Test
    void directRoomOpensOnlyToTheGuideOfTheRecruit() throws Exception {
        long guideId = newUser("가이드");
        long travelerId = newUser("여행자");
        long otherId = newUser("다른회원");
        long recruitId = newRecruit(guideId);
        String path = "/api/v1/chat/rooms/direct";
        String body = "{\"targetUserId\":%d,\"recruitId\":%d}";

        assertError(send("POST", path, token(travelerId), body.formatted(otherId, recruitId)), 403, "FORBIDDEN");
        assertError(send("POST", path, token(travelerId), body.formatted(999999999999L, recruitId)), 403,
                "FORBIDDEN");
        assertError(send("POST", path, token(guideId), body.formatted(travelerId, recruitId)), 403, "FORBIDDEN");
        assertThat(count("SELECT COUNT(*) FROM chat_rooms WHERE recruit_id = " + recruitId)).isZero();

        // 전에 모집 글 없이 만든 방은 목록과 이력에 그대로 남습니다.
        jdbc.sql("INSERT INTO chat_rooms (room_type, room_key, user_low_id, user_high_id)"
                + " VALUES ('DIRECT', :key, :low, :high)").param("key", "direct:" + travelerId + ":" + otherId + ":0")
                .param("low", travelerId).param("high", otherId).update();
        long oldRoom = count("SELECT room_id FROM chat_rooms WHERE user_low_id = " + travelerId);
        jdbc.sql("INSERT INTO chat_participants (room_id, user_id) VALUES (:room, :a), (:room, :b)")
                .param("room", oldRoom).param("a", travelerId).param("b", otherId).update();
        insertText(oldRoom, otherId, "예전 대화");
        assertThat(data(send("GET", "/api/v1/chat/rooms", token(travelerId), null)).path(0).path("roomId").asString())
                .isEqualTo(Long.toString(oldRoom));
        assertThat(data(send("GET", "/api/v1/chat/rooms/" + oldRoom + "/messages", token(travelerId), null))
                .path("messages").path(0).path("content").asString()).isEqualTo("예전 대화");
    }

    @Test
    void groupRoomTitleFollowsTheRecruitTitle() throws Exception {
        long ownerId = newUser("모임장");
        String owner = token(ownerId);
        long recruitId = newRecruit(ownerId);
        commands.createGroupRoom(recruitId, "처음 제목", ownerId);

        jdbc.sql("UPDATE guide_recruits SET title = '바꾼 제목' WHERE recruit_id = :id").param("id", recruitId).update();
        assertThat(data(send("GET", "/api/v1/chat/rooms", owner, null)).path(0).path("title").asString())
                .isEqualTo("바꾼 제목");

        // 글이 지워지면 방을 만들 때 저장한 제목입니다.
        jdbc.sql("DELETE FROM guide_recruits WHERE recruit_id = :id").param("id", recruitId).update();
        assertThat(data(send("GET", "/api/v1/chat/rooms", owner, null)).path(0).path("title").asString())
                .isEqualTo("처음 제목");
    }

    @Test
    void groupRoomCommandsAndLeaveSystemMessage() throws Exception {
        long ownerId = newUser("모임장");
        long memberId = newUser("모임원");
        long recruitId = newRecruit(ownerId);
        long roomId = commands.createGroupRoom(recruitId, "북촌 산책", ownerId);
        assertThat(commands.createGroupRoom(recruitId, "북촌 산책", ownerId)).isEqualTo(roomId);
        long notice = commands.sendSystemMessage(roomId, "모임 안내");
        assertThat(commands.addParticipant(roomId, memberId)).isTrue();
        assertThat(commands.addParticipant(roomId, memberId)).isFalse();
        assertThat(commands.findRoomIdsByRecruitId(recruitId)).containsExactly(roomId);

        // 늦게 들어온 회원도 들어오기 전 메시지를 이력으로 봅니다(미읽음으로는 세지 않음).
        JsonNode history = data(send("GET", "/api/v1/chat/rooms/" + roomId + "/messages", token(memberId), null));
        assertThat(history.path("messages").size()).isEqualTo(1);
        assertThat(history.path("messages").path(0).path("messageId").asString()).isEqualTo(Long.toString(notice));
        assertThat(history.path("messages").path(0).path("content").asString()).isEqualTo("모임 안내");
        assertThat(data(send("GET", "/api/v1/chat/rooms", token(memberId), null)).path(0).path("unreadCount")
                .asLong()).isZero();

        data(send("DELETE", "/api/v1/chat/rooms/" + roomId + "/leave", token(memberId), null));

        // 나가기 안내(LEAVE)는 미읽음 수와 목록의 마지막 메시지에 들어가지 않습니다.
        JsonNode rooms = data(send("GET", "/api/v1/chat/rooms", token(ownerId), null));
        assertThat(rooms.path(0).path("roomId").asString()).isEqualTo(Long.toString(roomId));
        assertThat(rooms.path(0).path("roomType").asString()).isEqualTo("GROUP");
        assertThat(rooms.path(0).path("title").asString()).isEqualTo("채팅 연결 모집");
        assertThat(rooms.path(0).path("otherUser").isNull()).isTrue();
        assertThat(rooms.path(0).path("lastMessage").path("messageId").asString()).isEqualTo(Long.toString(notice));
        assertThat(rooms.path(0).path("lastMessage").path("preview").asString()).isEqualTo("모임 안내");
        assertThat(rooms.path(0).path("unreadCount").asLong()).isEqualTo(1);
        // 이력에는 SYSTEM으로 보입니다.
        JsonNode ownerHistory = data(send("GET", "/api/v1/chat/rooms/" + roomId + "/messages", token(ownerId), null));
        assertThat(ownerHistory.path("messages").path(0).path("messageType").asString()).isEqualTo("SYSTEM");
        assertThat(ownerHistory.path("messages").path(0).path("content").asString()).isEqualTo("모임원님이 나갔습니다.");

        // 신청 취소용 나가기: 참여 중이면 나가게 하고 같은 안내를 남기며, 아니면 아무것도 하지 않습니다.
        assertThat(commands.addParticipant(roomId, memberId)).isTrue();
        assertThat(commands.leaveGroupRoom(recruitId, memberId)).isTrue();
        assertThat(commands.leaveGroupRoom(recruitId, memberId)).isFalse();
        assertThat(commands.leaveGroupRoom(newRecruit(ownerId), memberId)).isFalse();
        assertThat(count("SELECT COUNT(*) FROM chat_participants WHERE room_id = " + roomId)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM chat_messages WHERE room_id = " + roomId
                + " AND message_type = 'LEAVE' AND content LIKE '%님이 나갔습니다.'")).isEqualTo(2);
        assertThat(data(send("GET", "/api/v1/chat/rooms", token(ownerId), null)).path(0).path("unreadCount")
                .asLong()).isEqualTo(1);
    }

    /**
     * 그룹방 회원이 탈퇴하면 남은 참여자에게 "{닉네임}님이 탈퇴했습니다." 시스템 메시지가 남고 미읽음 수에 들어갑니다.
     * 탈퇴한 회원이 작성한 모집 글의 그룹방에는 남기지 않습니다.
     */
    @Test
    void groupRoomMemberWithdrawalLeavesSystemMessageExceptInOwnRecruitRoom() throws Exception {
        long ownerId = newUser("모임장");
        long otherId = newUser("남는모임원");
        long leavingId = newUser("탈퇴모임원");
        long roomId = commands.createGroupRoom(newRecruit(ownerId), "북촌 산책", ownerId);
        commands.addParticipant(roomId, otherId);
        commands.addParticipant(roomId, leavingId);
        // 탈퇴하는 회원이 작성한 모집 글의 그룹방
        long ownRecruit = newRecruit(leavingId);
        long ownRoomId = commands.createGroupRoom(ownRecruit, "내 모임", leavingId);
        commands.addParticipant(ownRoomId, otherId);

        transactions.executeWithoutResult(status -> {
            withdrawal.handleWithdrawal(leavingId);
            jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", leavingId).update();
        });
        userIds.remove(leavingId);
        recruitIds.remove(ownRecruit);

        assertThat(count("SELECT COUNT(*) FROM chat_participants WHERE room_id = " + roomId)).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM chat_messages WHERE room_id = " + roomId
                + " AND message_type = 'SYSTEM' AND sender_id IS NULL AND content = '탈퇴모임원님이 탈퇴했습니다.'"))
                .isEqualTo(1);
        for (long viewer : List.of(ownerId, otherId)) {
            JsonNode room = data(send("GET", "/api/v1/chat/rooms", token(viewer), null)).path(0);
            assertThat(room.path("roomId").asString()).isEqualTo(Long.toString(roomId));
            assertThat(room.path("unreadCount").asLong()).isEqualTo(1);
            assertThat(room.path("lastMessage").path("messageType").asString()).isEqualTo("SYSTEM");
            assertThat(room.path("lastMessage").path("preview").asString()).isEqualTo("탈퇴모임원님이 탈퇴했습니다.");
        }
        // 작성한 모집 글의 방: 안내 없이 참여자 행만 CASCADE로 지워집니다.
        assertThat(count("SELECT COUNT(*) FROM chat_messages WHERE room_id = " + ownRoomId)).isZero();
        assertThat(count("SELECT COUNT(*) FROM chat_participants WHERE room_id = " + ownRoomId)).isEqualTo(1);
    }

    /**
     * 1:1 방의 recruitId는 있는 모집 글이어야 하고(숨김·취소된 글도 됨), 모집 글이 지워지면 방은 남고 recruit_id만
     * NULL이 됩니다(FK ON DELETE SET NULL). 지워진 글의 ID로는 더 열 수 없습니다.
     */
    @Test
    void directRoomRecruitMustExistAndSurvivesRecruitDeletion() throws Exception {
        long guideId = newUser("가이드");
        String traveler = token(newUser("여행자"));
        String room = "/api/v1/chat/rooms/direct";

        assertError(send("POST", room, traveler, "{\"targetUserId\":" + guideId + ",\"recruitId\":999999999999}"),
                404, "NOT_FOUND");

        long recruitId = newRecruit(guideId);
        jdbc.sql("UPDATE guide_recruits SET is_hidden = 1, status = 'CANCELED' WHERE recruit_id = :id")
                .param("id", recruitId).update();
        JsonNode opened = data(send("POST", room, traveler,
                "{\"targetUserId\":" + guideId + ",\"recruitId\":\"" + recruitId + "\"}"));
        String roomId = opened.path("roomId").asString();
        assertThat(opened.path("recruitId").asString()).isEqualTo(Long.toString(recruitId));
        assertThat(count("SELECT recruit_id FROM chat_rooms WHERE room_id = " + roomId)).isEqualTo(recruitId);
        long groupId = commands.createGroupRoom(recruitId, "취소된 모임", guideId);

        jdbc.sql("DELETE FROM guide_recruits WHERE recruit_id = :id").param("id", recruitId).update();

        assertThat(count("SELECT COUNT(*) FROM chat_rooms WHERE room_id IN (" + roomId + "," + groupId
                + ") AND recruit_id IS NULL")).isEqualTo(2);
        JsonNode listed = data(send("GET", "/api/v1/chat/rooms", traveler, null)).path(0);
        assertThat(listed.path("roomId").asString()).isEqualTo(roomId);
        assertThat(listed.path("recruitId").isNull()).isTrue();
        assertError(send("POST", room, traveler, "{\"targetUserId\":" + guideId + ",\"recruitId\":" + recruitId + "}"),
                404, "NOT_FOUND");

        // 그룹방도 같습니다. 없는 모집 글이면 404이고, 지워진 글로는 남은 그룹방을 다시 얻지 못합니다.
        assertThatThrownBy(() -> commands.createGroupRoom(999999999999L, "없는 모임", guideId))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> commands.createGroupRoom(recruitId, "취소된 모임", guideId))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThat(count("SELECT COUNT(*) FROM chat_rooms WHERE room_key = 'group:999999999999'")).isZero();
    }

    // ---- 탈퇴·파일 ----

    @Test
    void withdrawalKeepsMessagesMakesDirectRoomReadOnlyAndLastLeaveCleansUp() throws Exception {
        long stayingId = newUser("남는회원");
        long leavingId = newUser("탈퇴회원");
        long strangerId = newUser("남남");
        String staying = token(stayingId);
        String leaving = token(leavingId);
        long roomId = Long.parseLong(data(send("POST", "/api/v1/chat/rooms/direct", staying,
                "{\"targetUserId\":" + leavingId + ",\"recruitId\":" + newRecruit(leavingId) + "}")).path("roomId")
                .asString());

        // 탈퇴 회원이 보낸 첨부(메시지에 붙음)와 붙이지 않은 업로드
        long sharedFile = uploadChatFile(leaving, "자료.txt");
        long orphanFile = uploadChatFile(leaving, "임시.txt");
        insertMessage(roomId, leavingId, "FILE", null, sharedFile);
        insertText(roomId, leavingId, "마지막 인사");

        // 참여자는 남의 첨부를 받을 수 있고, 참여자가 아니면 404
        String download = "/api/v1/files/" + sharedFile + "/download";
        assertThat(sendBytes(download, staying).statusCode()).isEqualTo(200);
        assertError(send("GET", download, token(strangerId), null), 404, "FILE_NOT_FOUND");
        assertError(send("GET", download, null, null), 404, "FILE_NOT_FOUND");

        // 탈퇴 트랜잭션: 채팅 처리 → 회원 삭제
        transactions.executeWithoutResult(status -> {
            withdrawal.handleWithdrawal(leavingId);
            jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", leavingId).update();
        });
        userIds.remove(leavingId);

        assertThat(count("SELECT is_read_only FROM chat_rooms WHERE room_id = " + roomId)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM chat_messages WHERE room_id = " + roomId
                + " AND sender_id IS NULL AND content = '마지막 인사'")).isEqualTo(1);
        Awaitility.await().untilAsserted(() ->
                assertThat(count("SELECT COUNT(*) FROM files WHERE file_id = " + orphanFile)).isZero());
        assertThat(count("SELECT COUNT(*) FROM files WHERE file_id = " + sharedFile
                + " AND uploader_id IS NULL AND pending_delete_at IS NULL")).isEqualTo(1);
        assertThat(sendBytes(download, staying).statusCode()).isEqualTo(200);

        JsonNode room = data(send("GET", "/api/v1/chat/rooms", staying, null)).path(0);
        assertThat(room.path("readOnly").asBoolean()).isTrue();
        assertThat(room.path("otherUser").path("userId").isNull()).isTrue();
        assertThat(room.path("otherUser").path("nickname").asString()).isEqualTo("탈퇴한 회원");
        assertThat(room.path("lastMessage").path("senderNickname").asString()).isEqualTo("탈퇴한 회원");
        JsonNode messages = data(send("GET", "/api/v1/chat/rooms/" + roomId + "/messages", staying, null));
        assertThat(messages.path("messages").path(0).path("senderId").isNull()).isTrue();
        assertThat(messages.path("messages").path(1).path("file").path("fileId").asString())
                .isEqualTo(Long.toString(sharedFile));

        // 남은 회원이 나가면 방·메시지·그 방에서만 쓰던 첨부를 정리합니다.
        data(send("DELETE", "/api/v1/chat/rooms/" + roomId + "/leave", staying, null));
        assertThat(count("SELECT COUNT(*) FROM chat_rooms WHERE room_id = " + roomId)).isZero();
        assertThat(count("SELECT COUNT(*) FROM chat_messages WHERE room_id = " + roomId)).isZero();
        Awaitility.await().untilAsserted(() ->
                assertThat(count("SELECT COUNT(*) FROM files WHERE file_id = " + sharedFile)).isZero());
    }

    /** 같은 가이드에게 문의한 방이 여러 개여도 모집 제목으로 구분합니다. */
    @Test
    void roomsShowTheCurrentRecruitTitle() throws Exception {
        long guideId = newUser("제목가이드");
        String member = token(newUser("문의회원"));
        List<Long> recruits = List.of(ChatFixtures.insertRecruit(jdbc, guideId, "바다 투어"),
                ChatFixtures.insertRecruit(jdbc, guideId, "시장 투어"));
        recruitIds.addAll(recruits);
        for (long recruitId : recruits) {
            JsonNode opened = data(send("POST", "/api/v1/chat/rooms/direct", member,
                    "{\"targetUserId\":" + guideId + ",\"recruitId\":" + recruitId + "}"));
            assertThat(opened.path("recruitTitle").asString()).isEqualTo(recruitId == recruits.get(0) ? "바다 투어" : "시장 투어");
            assertThat(opened.path("title").isNull()).isTrue();
        }
        long group = commands.createGroupRoom(recruits.get(0), "바다 투어", guideId);

        jdbc.sql("UPDATE guide_recruits SET title = '바다 산책', is_hidden = 1 WHERE recruit_id = :id")
                .param("id", recruits.get(0)).update();
        JsonNode rooms = data(send("GET", "/api/v1/chat/rooms", member, null));
        assertThat(rooms.size()).isEqualTo(2);
        assertThat(rooms).allSatisfy(room -> assertThat(room.path("recruitTitle").asString())
                .isEqualTo(room.path("recruitId").asString().equals(Long.toString(recruits.get(0)))
                        ? "바다 산책" : "시장 투어"));
        JsonNode groupRoom = data(send("GET", "/api/v1/chat/rooms", token(guideId), null)).valueStream()
                .filter(room -> room.path("roomId").asString().equals(Long.toString(group))).findFirst().orElseThrow();
        assertThat(groupRoom.path("title").asString()).isEqualTo("바다 산책");
        assertThat(groupRoom.path("recruitTitle").asString()).isEqualTo("바다 산책");

        jdbc.sql("DELETE FROM guide_recruits WHERE recruit_id = :id").param("id", recruits.get(0)).update();
        JsonNode orphan = data(send("GET", "/api/v1/chat/rooms", member, null)).valueStream()
                .filter(room -> room.path("recruitId").isNull()).findFirst().orElseThrow();
        assertThat(orphan.has("recruitTitle")).isTrue();
        assertThat(orphan.path("recruitTitle").isNull()).isTrue();
    }

    // ---- STOMP ----

    /** 서버가 10초마다 신호를 보내고, 클라이언트의 신호가 끊기면 연결을 닫습니다. */
    @Test
    void heartbeatKeepsTellingAndClosesSilentConnections() throws Exception {
        BlockingQueue<String> frames = new LinkedBlockingQueue<>();
        CompletableFuture<Void> closed = new CompletableFuture<>();
        var socket = http.newWebSocketBuilder().subprotocols("v12.stomp").buildAsync(
                URI.create("ws://127.0.0.1:" + port + "/ws-stomp"), new java.net.http.WebSocket.Listener() {
                    @Override
                    public java.util.concurrent.CompletionStage<?> onText(java.net.http.WebSocket ws,
                                                                          CharSequence data, boolean last) {
                        frames.add(data.toString());
                        ws.request(1);
                        return null;
                    }

                    @Override
                    public java.util.concurrent.CompletionStage<?> onClose(java.net.http.WebSocket ws, int status,
                                                                           String reason) {
                        closed.complete(null);
                        return null;
                    }

                    @Override
                    public void onError(java.net.http.WebSocket ws, Throwable error) {
                        closed.complete(null);
                    }
                }).get(WAIT_SECONDS, TimeUnit.SECONDS);
        socket.sendText("CONNECT\naccept-version:1.2\nheart-beat:10000,10000\nAuthorization:Bearer "
                + token(newUser("조용한회원")) + "\n\n\0", true);

        assertThat(frames.poll(WAIT_SECONDS, TimeUnit.SECONDS)).startsWith("CONNECTED").contains("heart-beat:10000,10000");
        // Spring은 10초마다 보고 마지막 전송에서 10초가 넘었을 때만 보내므로, 첫 신호는 늦으면 20초를 조금 넘어 옵니다.
        assertThat(frames.poll(30, TimeUnit.SECONDS)).isEqualTo("\n");
        closed.get(45, TimeUnit.SECONDS);
    }

    @Test
    void stompConnectSubscribeSendAndErrors() throws Exception {
        long aliceId = newUser("앨리스");
        long bobId = newUser("밥");
        long carolId = newUser("캐럴");
        String alice = token(aliceId);
        String openWithBob = "{\"targetUserId\":" + bobId + ",\"recruitId\":" + newRecruit(bobId) + "}";
        long roomId = Long.parseLong(data(send("POST", "/api/v1/chat/rooms/direct", alice,
                openWithBob)).path("roomId").asString());

        // CONNECT 인증 실패는 ERROR 프레임(message 헤더에 코드) 뒤 연결 종료
        Probe noToken = new Probe();
        connectRaw(null, noToken);
        assertThat(noToken.awaitError()).isEqualTo("UNAUTHORIZED");
        Probe badToken = new Probe();
        connectRaw("Bearer not-a-token", badToken);
        assertThat(badToken.awaitError()).isEqualTo("UNAUTHORIZED");

        // 다른 출처의 핸드셰이크는 거부
        assertThatThrownBy(() -> client().connectAsync("ws://127.0.0.1:" + port + "/ws-stomp",
                headersWithOrigin("http://evil.example"), connectHeaders(alice), new Probe())
                .get(WAIT_SECONDS, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class);

        Probe bobProbe = new Probe();
        StompSession bob = connect(token(bobId), bobProbe);
        BlockingQueue<JsonNode> bobRoom = subscribe(bob, "/sub/chat/rooms/" + roomId);
        BlockingQueue<JsonNode> bobUpdates = subscribe(bob, "/sub/users/" + bobId + "/chat-updates");
        Probe aliceProbe = new Probe();
        StompSession aliceSession = connect(alice, aliceProbe);
        BlockingQueue<JsonNode> aliceErrors = subscribe(aliceSession, "/user/queue/errors");
        BlockingQueue<JsonNode> aliceRoom = subscribe(aliceSession, "/sub/chat/rooms/" + roomId);
        awaitSubscribed(bobId, "/sub/chat/rooms/" + roomId, "/sub/users/" + bobId + "/chat-updates");
        awaitSubscribed(aliceId, "/user/queue/errors", "/sub/chat/rooms/" + roomId);

        publish(aliceSession, "{\"roomId\":\"" + roomId + "\",\"messageType\":\"TEXT\",\"content\":\"안녕 밥\"}");
        JsonNode message = await(bobRoom);
        assertThat(message.path("content").asString()).isEqualTo("안녕 밥");
        assertThat(message.path("senderId").asString()).isEqualTo(Long.toString(aliceId));
        assertThat(message.path("roomId").asString()).isEqualTo(Long.toString(roomId));
        assertThat(await(aliceRoom).path("messageId").asString()).isEqualTo(message.path("messageId").asString());
        JsonNode update = await(bobUpdates);
        assertThat(update.path("roomId").asString()).isEqualTo(Long.toString(roomId));
        assertThat(update.path("unreadCount").asLong()).isEqualTo(1);
        assertThat(update.path("lastMessage").path("preview").asString()).isEqualTo("안녕 밥");

        // SEND 처리 오류는 보낸 세션의 /user/queue/errors로 가고 연결은 유지됩니다.
        publish(aliceSession, "{\"roomId\":" + roomId + ",\"messageType\":\"SYSTEM\",\"content\":\"가짜\"}");
        assertThat(await(aliceErrors).path("code").asString()).isEqualTo("INVALID_REQUEST");
        publish(aliceSession, "{\"roomId\":" + roomId + ",\"messageType\":\"FILE\",\"fileId\":999999999999}");
        assertThat(await(aliceErrors).path("code").asString()).isEqualTo("FILE_NOT_FOUND");
        publish(aliceSession, "not json");
        assertThat(await(aliceErrors).path("code").asString()).isEqualTo("INVALID_REQUEST");
        assertThat(aliceSession.isConnected()).isTrue();

        // 파일 첨부: 내 CHAT 파일만, 메시지에 파일 메타데이터가 실립니다.
        long fileId = uploadChatFile(alice, "사진.png");
        publish(aliceSession, "{\"roomId\":" + roomId + ",\"messageType\":\"IMAGE\",\"fileId\":\"" + fileId + "\"}");
        JsonNode image = await(bobRoom);
        assertThat(image.path("messageType").asString()).isEqualTo("IMAGE");
        assertThat(image.path("file").path("fileId").asString()).isEqualTo(Long.toString(fileId));
        assertThat(image.path("file").path("contentType").asString()).isEqualTo("image/png");
        assertThat(await(aliceRoom).path("messageType").asString()).isEqualTo("IMAGE");
        assertThat(sendBytes("/api/v1/files/" + fileId + "/download", token(bobId)).statusCode()).isEqualTo(200);

        // 구독 권한: 남의 방·남의 목록 갱신은 ERROR 프레임 후 연결 종료
        Probe carolProbe = new Probe();
        StompSession carol = connect(token(carolId), carolProbe);
        carol.subscribe("/sub/chat/rooms/" + roomId, new QueueHandler(new LinkedBlockingQueue<>()));
        assertThat(carolProbe.awaitError()).isEqualTo("NOT_FOUND");
        Probe carolProbe2 = new Probe();
        StompSession carol2 = connect(token(carolId), carolProbe2);
        carol2.subscribe("/sub/users/" + bobId + "/chat-updates", new QueueHandler(new LinkedBlockingQueue<>()));
        assertThat(carolProbe2.awaitError()).isEqualTo("FORBIDDEN");
        // 브로커 목적지로 직접 SEND해 남을 흉내 낼 수 없습니다.
        Probe carolProbe3 = new Probe();
        StompSession carol3 = connect(token(carolId), carolProbe3);
        StompHeaders spoof = new StompHeaders();
        spoof.setDestination("/sub/chat/rooms/" + roomId);
        carol3.send(spoof, "{\"content\":\"가짜\"}".getBytes(StandardCharsets.UTF_8));
        assertThat(carolProbe3.awaitError()).isEqualTo("FORBIDDEN");
        assertThat(bobRoom.poll(500, TimeUnit.MILLISECONDS)).isNull();

        // 방을 나가면 남은 회원의 방 구독에 나가기 안내가 SYSTEM으로 오고, 나간 회원은 기존 구독으로 더는 받지 않습니다.
        data(send("DELETE", "/api/v1/chat/rooms/" + roomId + "/leave", token(bobId), null));
        JsonNode left = await(aliceRoom);
        assertThat(left.path("messageType").asString()).isEqualTo("SYSTEM");
        assertThat(left.path("content").asString()).endsWith("님이 나갔습니다.");
        assertThat(left.path("senderId").isNull()).isTrue();
        // 상대가 나간 1:1 방에는 보낼 수 없고 저장도 되지 않습니다. 시스템 메시지는 그대로 남습니다.
        String text = "{\"roomId\":" + roomId + ",\"messageType\":\"TEXT\",\"content\":\"아직 있어?\"}";
        publish(aliceSession, text);
        assertThat(await(aliceErrors).path("code").asString()).isEqualTo("CHAT_PARTNER_LEFT");
        assertThat(count("SELECT COUNT(*) FROM chat_messages WHERE content = '아직 있어?' AND room_id = " + roomId))
                .isZero();
        commands.sendSystemMessage(roomId, "모집이 취소되었습니다");
        assertThat(await(aliceRoom).path("content").asString()).isEqualTo("모집이 취소되었습니다");
        assertThat(bobRoom.poll(1, TimeUnit.SECONDS)).isNull();

        // 방을 다시 열어 상대가 다시 참여하면 보낼 수 있습니다.
        data(send("POST", "/api/v1/chat/rooms/direct", alice, openWithBob));
        publish(aliceSession, text);
        assertThat(await(aliceRoom).path("content").asString()).isEqualTo("아직 있어?");
    }

    @Test
    void stompReadOnlyRoomRejectsAndExpiredTokenClosesConnection() throws Exception {
        long stayingId = newUser("남는회원");
        long leavingId = newUser("떠날회원");
        String staying = token(stayingId);
        long roomId = Long.parseLong(data(send("POST", "/api/v1/chat/rooms/direct", staying,
                "{\"targetUserId\":" + leavingId + ",\"recruitId\":" + newRecruit(leavingId) + "}")).path("roomId")
                .asString());

        Probe leavingProbe = new Probe();
        connect(token(leavingId), leavingProbe);
        Probe stayingProbe = new Probe();
        StompSession session = connect(staying, stayingProbe);
        BlockingQueue<JsonNode> errors = subscribe(session, "/user/queue/errors");
        BlockingQueue<JsonNode> updates = subscribe(session, "/sub/users/" + stayingId + "/chat-updates");
        awaitSubscribed(stayingId, "/user/queue/errors", "/sub/users/" + stayingId + "/chat-updates");

        transactions.executeWithoutResult(status -> {
            withdrawal.handleWithdrawal(leavingId);
            jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", leavingId).update();
        });
        userIds.remove(leavingId);

        // 커밋 후: 남은 회원에게 읽기 전용 방 요약, 탈퇴 회원 연결 종료
        JsonNode update = await(updates);
        assertThat(update.path("readOnly").asBoolean()).isTrue();
        assertThat(update.path("otherUser").path("nickname").asString()).isEqualTo("탈퇴한 회원");
        assertThat(leavingProbe.awaitClosed()).isTrue();

        publish(session, "{\"roomId\":" + roomId + ",\"messageType\":\"TEXT\",\"content\":\"여보세요\"}");
        assertThat(await(errors).path("code").asString()).isEqualTo("CHAT_ROOM_READ_ONLY");
        assertThat(count("SELECT COUNT(*) FROM chat_messages WHERE room_id = " + roomId)).isZero();

        // 액세스 토큰이 만료되면 서버가 연결을 끊습니다(남은 시간 2초짜리 토큰).
        String shortLived = tokens.access(stayingId, Instant.now().minus(Duration.ofHours(1)).plusSeconds(2))
                .getTokenValue();
        Probe expiring = new Probe();
        connect(shortLived, expiring);
        assertThat(expiring.awaitClosed()).isTrue();
    }

    // ---- helpers ----

    private long newUser(String nickname) {
        LocalDateTime now = LocalDateTime.now();
        long id = users.signUp("google", UUID.randomUUID().toString(), nickname, now, now).getUserId();
        userIds.add(id);
        return id;
    }

    private String nickname(long userId) {
        return jdbc.sql("SELECT nickname FROM users WHERE user_id = :id").param("id", userId).query(String.class)
                .single();
    }

    private String token(long userId) {
        return sessions.open(userId).getAccessToken();
    }

    private long newRecruit(long guideId) {
        long id = ChatFixtures.insertRecruit(jdbc, guideId, "채팅 연결 모집");
        recruitIds.add(id);
        return id;
    }

    private long insertText(long roomId, long senderId, String content) {
        return insertMessage(roomId, senderId, "TEXT", content, null);
    }

    /** 서비스를 거치지 않고 메시지를 넣습니다. 서비스의 메시지 저장처럼 방의 마지막 메시지 ID도 갱신합니다. */
    private long insertMessage(long roomId, long senderId, String type, String content, Long fileId) {
        return transactions.execute(status -> {
            jdbc.sql("SELECT room_id FROM chat_rooms WHERE room_id = :room FOR UPDATE").param("room", roomId)
                    .query(Long.class).single();
            jdbc.sql("INSERT INTO chat_messages (room_id, sender_id, message_type, content, file_id)"
                    + " VALUES (:room, :sender, :type, :content, :file)").param("room", roomId)
                    .param("sender", senderId).param("type", type).param("content", content).param("file", fileId)
                    .update();
            long messageId = jdbc.sql("SELECT LAST_INSERT_ID()").query(Long.class).single();
            jdbc.sql("UPDATE chat_rooms SET last_message_id = :id WHERE room_id = :room").param("id", messageId)
                    .param("room", roomId).update();
            return messageId;
        });
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    private long uploadChatFile(String token, String filename) throws Exception {
        String boundary = "masil-" + UUID.randomUUID();
        var body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"domainType\"\r\n\r\nCHAT\r\n--"
                + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + filename
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(filename.endsWith(".png") ? ImageSamples.plain("png") : "chat file".getBytes(StandardCharsets.UTF_8));
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/files"))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()));
        long fileId = Long.parseLong(data(http.send(request.build(), HttpResponse.BodyHandlers.ofString()))
                .path("fileId").asString());
        fileIds.add(fileId);
        return fileId;
    }

    private HttpResponse<String> send(String method, String path, String token, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<byte[]> sendBytes(String path, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET();
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private JsonNode data(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return json.readTree(response.body()).path("data");
    }

    private static void assertUsage(JsonNode usage, int remaining, String status) {
        assertThat(usage.path("dailyLimit").asInt()).isEqualTo(10);
        assertThat(usage.path("remaining").isInt()).isTrue();
        assertThat(usage.path("remaining").asInt()).isEqualTo(remaining);
        assertThat(usage.path("status").asString()).isEqualTo(status);
    }

    private void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        JsonNode body = json.readTree(response.body());
        assertThat(body.path("success").asBoolean()).isFalse();
        assertThat(body.path("code").asString()).isEqualTo(code);
    }

    private WebSocketStompClient client() {
        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new RawJsonConverter());
        return client;
    }

    private static StompHeaders connectHeaders(String token) {
        StompHeaders headers = new StompHeaders();
        if (token != null) {
            headers.add("Authorization", token.startsWith("Bearer ") ? token : "Bearer " + token);
        }
        return headers;
    }

    private static WebSocketHttpHeaders headersWithOrigin(String origin) {
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.setOrigin(origin);
        return headers;
    }

    /** 인증 실패 확인용: CONNECTED를 기다리지 않습니다. authorization은 헤더 값 그대로입니다. */
    private void connectRaw(String authorization, Probe probe) {
        StompHeaders headers = new StompHeaders();
        if (authorization != null) {
            headers.add("Authorization", authorization);
        }
        client().connectAsync("ws://127.0.0.1:" + port + "/ws-stomp", new WebSocketHttpHeaders(), headers, probe);
    }

    private StompSession connect(String token, Probe probe) throws Exception {
        CompletableFuture<StompSession> future = client().connectAsync("ws://127.0.0.1:" + port + "/ws-stomp",
                headersWithOrigin("http://127.0.0.1:" + port), connectHeaders(token), probe);
        StompSession session = future.get(WAIT_SECONDS, TimeUnit.SECONDS);
        stompSessions.add(session);
        return session;
    }

    private BlockingQueue<JsonNode> subscribe(StompSession session, String destination) {
        BlockingQueue<JsonNode> queue = new LinkedBlockingQueue<>();
        session.subscribe(destination, new QueueHandler(queue));
        return queue;
    }

    /** SUBSCRIBE는 응답이 없으므로, 서버의 구독 등록(SimpUserRegistry)을 확인한 뒤 브로커 반영을 잠깐 기다립니다. */
    private void awaitSubscribed(long userId, String... destinations) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
        for (String destination : destinations) {
            while (userRegistry.findSubscriptions(sub -> destination.equals(sub.getDestination())
                    && Long.toString(userId).equals(sub.getSession().getUser().getName())).isEmpty()) {
                assertThat(System.nanoTime()).as("subscription " + destination).isLessThan(deadline);
                Thread.sleep(20);
            }
        }
        Thread.sleep(200);
    }

    private static void publish(StompSession session, String body) {
        StompHeaders headers = new StompHeaders();
        headers.setDestination("/pub/chat/messages");
        headers.setContentType(org.springframework.util.MimeTypeUtils.APPLICATION_JSON);
        session.send(headers, body.getBytes(StandardCharsets.UTF_8));
    }

    private static JsonNode await(BlockingQueue<JsonNode> queue) throws InterruptedException {
        JsonNode value = queue.poll(WAIT_SECONDS, TimeUnit.SECONDS);
        assertThat(value).as("STOMP message").isNotNull();
        return value;
    }

    /** 받은 요청 본문을 AI_REQUESTS에 모으고 aiAnswer를 Claude 응답 모양으로 돌려줍니다. */
    private static HttpServer startAi() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/", exchange -> {
                AI_REQUESTS.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                whileAiAnswers.run();
                byte[] body = JsonMapper.builder().build().writeValueAsBytes(Map.of("id", "msg_1",
                        "type", "message", "role", "assistant", "model", "m", "stop_reason", "end_turn",
                        "content", List.of(Map.of("type", "text", "text", aiAnswer)),
                        "usage", Map.of("input_tokens", 10, "output_tokens", 5)));
                exchange.getResponseHeaders().set("Content-Type", "application/json;charset=utf-8");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static Path createUploadDir() {
        try {
            return Files.createTempDirectory("masil-chat-api-test");
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** STOMP 본문을 byte[] 그대로 주고받습니다. */
    private static final class RawJsonConverter implements MessageConverter {
        @Override
        public Object fromMessage(Message<?> message, Class<?> targetClass) {
            return message.getPayload();
        }

        @Override
        public Message<?> toMessage(Object payload, MessageHeaders headers) {
            byte[] bytes = payload instanceof byte[] raw ? raw : payload.toString().getBytes(StandardCharsets.UTF_8);
            return MessageBuilder.createMessage(bytes, headers);
        }
    }

    private final class QueueHandler implements StompFrameHandler {
        private final BlockingQueue<JsonNode> queue;

        private QueueHandler(BlockingQueue<JsonNode> queue) {
            this.queue = queue;
        }

        @Override
        public Type getPayloadType(StompHeaders headers) {
            return byte[].class;
        }

        @Override
        public void handleFrame(StompHeaders headers, Object payload) {
            queue.add(json.readTree((byte[]) payload));
        }
    }

    /** 연결 단위 이벤트(ERROR 프레임, 연결 끊김)를 모읍니다. */
    private static final class Probe extends StompSessionHandlerAdapter {
        private final BlockingQueue<String> errors = new LinkedBlockingQueue<>();
        private final CompletableFuture<Boolean> closed = new CompletableFuture<>();

        @Override
        public Type getPayloadType(StompHeaders headers) {
            return byte[].class;
        }

        @Override
        public void handleFrame(StompHeaders headers, Object payload) {
            errors.add(String.valueOf(headers.getFirst("message")));
        }

        @Override
        public void handleException(StompSession session, StompCommand command, StompHeaders headers,
                                    byte[] payload, Throwable exception) {
            errors.add("EXCEPTION " + exception);
        }

        @Override
        public void handleTransportError(StompSession session, Throwable exception) {
            closed.complete(true);
        }

        String awaitError() throws InterruptedException {
            String code = errors.poll(WAIT_SECONDS, TimeUnit.SECONDS);
            assertThat(code).as("STOMP ERROR frame").isNotNull();
            return code;
        }

        boolean awaitClosed() throws Exception {
            return closed.get(WAIT_SECONDS, TimeUnit.SECONDS);
        }
    }
}
