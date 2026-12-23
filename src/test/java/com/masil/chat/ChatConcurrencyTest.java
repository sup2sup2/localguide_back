package com.masil.chat;

import static com.masil.chat.ChatFixtures.request;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.session.SqlSessionFactory;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import com.masil.chat.domain.ChatRoomKeys;
import com.masil.chat.dto.ChatBroadcastEvent;
import com.masil.chat.dto.ChatDirectRoomRequest;
import com.masil.chat.dto.ChatMessageSendRequest;
import com.masil.chat.dto.ChatReadRequest;
import com.masil.chat.dto.ChatRoomResponse;
import com.masil.chat.service.ChatMessageService;
import com.masil.chat.service.ChatRoomCommandService;
import com.masil.chat.service.ChatRoomService;
import com.masil.chat.service.ChatWithdrawalService;
import com.masil.file.domain.FileDomainType;
import com.masil.file.service.FileService;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.user.service.UserService;

/**
 * 채팅의 동시 실행·잠금 규칙(InnoDB REPEATABLE READ)을 실제 MySQL에서 여러 스레드로 확인합니다.
 * 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다. 각 테스트는 한 트랜잭션을 열어 둔 채 다른 스레드의 작업을 실행해
 * 겹치는 순서를 직접 만듭니다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties =
        "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=")
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
@Import(ChatConcurrencyTest.Pushed.class)
class ChatConcurrencyTest {
    private static final Path UPLOAD_DIR = createUploadDir();
    private static final long WAIT_SECONDS = 15;
    private static final List<ChatBroadcastEvent> pushed = new CopyOnWriteArrayList<>();

    @Autowired
    UserService users;

    @Autowired
    ChatRoomService roomService;

    @Autowired
    ChatRoomCommandService commands;

    @Autowired
    ChatMessageService messageService;

    @Autowired
    ChatWithdrawalService withdrawal;

    @Autowired
    FileService fileService;

    @Autowired
    TransactionTemplate transactions;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    SqlSessionFactory sqlSessions;

    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private final List<Long> userIds = new ArrayList<>();
    private final List<Long> groupRoomIds = new ArrayList<>();
    private final List<Long> fileIds = new ArrayList<>();
    private final List<Long> recruitIds = new ArrayList<>();

    @DynamicPropertySource
    static void uploadDir(DynamicPropertyRegistry registry) {
        registry.add("masil.file.upload-dir", UPLOAD_DIR::toString);
    }

    @AfterEach
    void cleanUp() throws InterruptedException {
        pool.shutdownNow();
        pool.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS);
        List<Long> ids = userIds.isEmpty() ? List.of(-1L) : userIds;
        // 방은 회원을 지워도·모두 나가도 남으므로 먼저 지웁니다(참여자·메시지는 CASCADE).
        jdbc.sql("DELETE FROM chat_rooms WHERE user_low_id IN (:ids) OR user_high_id IN (:ids)").param("ids", ids)
                .update();
        groupRoomIds.forEach(id -> jdbc.sql("DELETE FROM chat_rooms WHERE room_id = :id").param("id", id).update());
        ChatFixtures.deleteRecruits(jdbc, recruitIds);
        fileIds.forEach(id -> jdbc.sql("DELETE FROM files WHERE file_id = :id").param("id", id).update());
        userIds.forEach(id -> jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", id).update());
    }

    @AfterAll
    static void removeUploadDir() throws IOException {
        try (var paths = Files.walk(UPLOAD_DIR)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    // ---- S1: 같은 두 회원의 1:1 방을 동시에 열기 ----

    /**
     * 먼저 방을 만든 트랜잭션(winner)이 커밋하기 전에 문의자가 같은 방을 두 번 동시에 엽니다(두 탭, 두 번 누르기). 두 요청은 room_key 중복 검사에서
     * winner의 커밋을 기다린 뒤 중복 키로 실패하고, winner의 방을 찾아 정상 응답해야 합니다(예전에는 스냅숏 때문에 404).
     */
    @Test
    void concurrentOpensWaitingOnTheCreatorBothReturnTheCreatorsRoom() throws Exception {
        long a = newUser("동시가");
        long b = newUser("동시나");
        long recruitId = newRecruit(b);
        String key = ChatRoomKeys.direct(a, b, recruitId);
        CountDownLatch created = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<Long> creator = submit(() -> transactions.execute(status -> {
            jdbc.sql("INSERT INTO chat_rooms (room_type, recruit_id, room_key, user_low_id, user_high_id)"
                    + " VALUES ('DIRECT', :recruit, :key, :low, :high)").param("recruit", recruitId).param("key", key)
                    .param("low", Math.min(a, b)).param("high", Math.max(a, b)).update();
            long roomId = jdbc.sql("SELECT LAST_INSERT_ID()").query(Long.class).single();
            jdbc.sql("INSERT INTO chat_participants (room_id, user_id) VALUES (:room, :a), (:room, :b)")
                    .param("room", roomId).param("a", a).param("b", b).update();
            created.countDown();
            await(release);
            return roomId;
        }));
        await(created);

        Future<ChatRoomResponse> first = submit(() -> roomService.openDirectRoom(a, direct(b, recruitId)));
        Future<ChatRoomResponse> second = submit(() -> roomService.openDirectRoom(a, direct(b, recruitId)));
        // 두 요청이 모두 room_key 중복 검사에서 creator의 잠금을 기다리는 것을 확인한 뒤 커밋합니다.
        awaitWaitingStatements("INSERT INTO chat_rooms", 2);
        release.countDown();

        long roomId = creator.get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertThat(first.get(WAIT_SECONDS, TimeUnit.SECONDS).getRoomId()).isEqualTo(Long.toString(roomId));
        assertThat(second.get(WAIT_SECONDS, TimeUnit.SECONDS).getRoomId()).isEqualTo(Long.toString(roomId));
        assertThat(count("SELECT COUNT(*) FROM chat_rooms WHERE room_key = '" + key + "'")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM chat_participants WHERE room_id = " + roomId)).isEqualTo(2);
    }

    /** 아무도 방을 만들지 않은 상태에서 문의자가 두 번 동시에 엽니다(여러 번). 둘 다 성공하고 같은 방, 참여자 둘입니다. */
    @Test
    void racingFirstOpensBothSucceedWithOneRoom() throws Exception {
        for (int round = 0; round < 5; round++) {
            long a = newUser("경주가");
            long b = newUser("경주나");
            long recruitId = newRecruit(b);
            CountDownLatch start = new CountDownLatch(1);
            Callable<ChatRoomResponse> open = () -> {
                await(start);
                return roomService.openDirectRoom(a, direct(b, recruitId));
            };
            Future<ChatRoomResponse> first = submit(open);
            Future<ChatRoomResponse> second = submit(open);
            start.countDown();

            String roomId = first.get(WAIT_SECONDS, TimeUnit.SECONDS).getRoomId();
            assertThat(second.get(WAIT_SECONDS, TimeUnit.SECONDS).getRoomId()).isEqualTo(roomId);
            assertThat(count("SELECT COUNT(*) FROM chat_rooms WHERE room_key = '"
                    + ChatRoomKeys.direct(a, b, recruitId) + "'")).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM chat_participants WHERE room_id = " + roomId)).isEqualTo(2);
        }
    }

    // ---- S2: 탈퇴 처리는 그 회원의 방만 잠급니다 ----

    /**
     * 회원 W의 탈퇴 처리 트랜잭션이 잠금을 쥔 동안, W와 상관없는 두 회원이 새 1:1 방을 만들 수 있어야 합니다.
     * 예전에는 room_key를 잘라 비교하는 전체 스캔 FOR UPDATE가 모든 방 행과 끝 간격까지 잠가 새 방 INSERT가 막혔습니다.
     * <p>
     * 인덱스 같음 조건의 잠금도 앞뒤 간격을 잠그므로, 새 방의 인덱스 항목이 W의 항목과 같은 간격에 들어가지 않도록
     * 회원 ID 순서(C &lt; D &lt; X &lt; W)와 사이를 나누는 방 (D, X)를 둡니다.
     */
    @Test
    void withdrawalDoesNotBlockUnrelatedRoomCreation() throws Exception {
        long c = newUser("무관다");
        long d = newUser("무관라");
        long x = newUser("상대마");
        long w = newUser("탈퇴바");
        openDirect(d, x);
        long withdrawnRoom = openDirect(x, w);
        long unrelatedRecruit = newRecruit(d);

        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<?> withdrawing = submit(() -> {
            transactions.executeWithoutResult(status -> {
                withdrawal.handleWithdrawal(w);
                locked.countDown();
                await(release);
                status.setRollbackOnly();
            });
            return null;
        });
        try {
            await(locked);
            Future<ChatRoomResponse> unrelated = submit(() -> roomService.openDirectRoom(c, direct(d, unrelatedRecruit)));
            ChatRoomResponse room = unrelated.get(5, TimeUnit.SECONDS);
            assertThat(count("SELECT COUNT(*) FROM chat_participants WHERE room_id = " + room.getRoomId()))
                    .isEqualTo(2);
        } catch (TimeoutException ex) {
            throw new AssertionError("Unrelated room creation was blocked by the withdrawal locks", ex);
        } finally {
            release.countDown();
        }
        withdrawing.get(WAIT_SECONDS, TimeUnit.SECONDS);
        // 탈퇴 트랜잭션은 롤백했습니다.
        assertThat(count("SELECT is_read_only FROM chat_rooms WHERE room_id = " + withdrawnRoom)).isZero();
    }

    // ---- S3: 탈퇴 처리의 "아직 참여 중 / 아직 참조됨" 판단은 최신 상태로 ----

    /**
     * 탈퇴 트랜잭션의 스냅숏이 만들어진 뒤에 커밋된 변경(상대의 다시 참여, 다른 방에 같은 파일 전송, 미연결 업로드를
     * 메시지에 붙임)을 탈퇴 처리가 반영해야 합니다. 예전에는 스냅숏을 읽어 다시 참여한 방과 쓰이는 첨부를 지웠습니다.
     */
    @Test
    void withdrawalSeesRejoinAndFileReferencesCommittedAfterItsSnapshot() throws Exception {
        long w = newUser("탈퇴사");
        long b = newUser("나간아");
        long c = newUser("다시자");
        long lonelyRoom = openDirect(w, b);
        long recruitId = newRecruit(c);
        long rejoinRoom = Long.parseLong(roomService.openDirectRoom(w, direct(c, recruitId)).getRoomId());
        long keptRoom = openDirect(w, c);
        long sharedFile = upload(w, "공유.txt");
        long lateFile = upload(w, "나중.txt");
        long orphanFile = upload(w, "고아.txt");
        sendFile(w, lonelyRoom, sharedFile);
        roomService.leave(b, lonelyRoom);
        roomService.leave(c, rejoinRoom);

        CountDownLatch snapshotTaken = new CountDownLatch(1);
        CountDownLatch proceed = new CountDownLatch(1);
        Future<?> withdrawing = submit(() -> {
            transactions.executeWithoutResult(status -> {
                // 일반 SELECT로 이 트랜잭션의 스냅숏(read view)을 고정합니다.
                jdbc.sql("SELECT COUNT(*) FROM chat_participants").query(Long.class).single();
                snapshotTaken.countDown();
                await(proceed);
                withdrawal.handleWithdrawal(w);
                jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", w).update();
            });
            return null;
        });
        await(snapshotTaken);
        // 스냅숏 뒤에 커밋되는 변경
        roomService.openDirectRoom(w, direct(c, recruitId));
        sendFile(w, keptRoom, sharedFile);
        sendFile(w, keptRoom, lateFile);
        proceed.countDown();
        withdrawing.get(WAIT_SECONDS, TimeUnit.SECONDS);
        userIds.remove(w);

        // 상대가 이미 나간 방만 지우고, 다시 참여한 방은 읽기 전용으로 남습니다.
        assertThat(count("SELECT COUNT(*) FROM chat_rooms WHERE room_id = " + lonelyRoom)).isZero();
        assertThat(count("SELECT is_read_only FROM chat_rooms WHERE room_id = " + rejoinRoom)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM chat_participants WHERE room_id = " + rejoinRoom
                + " AND user_id = " + c)).isEqualTo(1);
        assertThat(count("SELECT is_read_only FROM chat_rooms WHERE room_id = " + keptRoom)).isEqualTo(1);
        // 남는 메시지가 참조하는 첨부는 보존하고, 어디에도 붙지 않은 업로드만 지웁니다.
        assertThat(count("SELECT COUNT(*) FROM files WHERE pending_delete_at IS NULL AND file_id IN ("
                + sharedFile + "," + lateFile + ")")).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM chat_messages WHERE room_id = " + keptRoom
                + " AND file_id IS NOT NULL")).isEqualTo(2);
        Awaitility.await().untilAsserted(() ->
                assertThat(count("SELECT COUNT(*) FROM files WHERE file_id = " + orphanFile)).isZero());
    }

    /**
     * 탈퇴 트랜잭션이 handleWithdrawal 전에 일반 SELECT를 해(예: 모집 취소 시스템 메시지) 스냅숏이 방 잠금보다 먼저
     * 만들어진 경우입니다. 그 뒤 상대가 1:1 방에 파일을 보내고 나가면, 탈퇴 처리가 그 방을 지울 때 스냅숏 읽기로는 첨부가
     * 보이지 않습니다. 잠금 읽기로 다시 확인해 그 파일도 삭제 대기로 표시해야 합니다(예전에는 파일이 남았습니다).
     */
    @Test
    void withdrawalMarksAttachmentsCommittedAfterAnEarlierSnapshotInTheDeletedRoom() throws Exception {
        long w = newUser("탈퇴차");
        long b = newUser("나간카");
        long room = openDirect(w, b);
        long lateAttachment = upload(b, "늦은첨부.txt");

        CountDownLatch snapshotTaken = new CountDownLatch(1);
        CountDownLatch proceed = new CountDownLatch(1);
        Future<Boolean> withdrawing = submit(() -> transactions.execute(status -> {
            // 일반 SELECT로 이 트랜잭션의 스냅숏(read view)을 고정합니다.
            jdbc.sql("SELECT COUNT(*) FROM chat_messages").query(Long.class).single();
            snapshotTaken.countDown();
            await(proceed);
            withdrawal.handleWithdrawal(w);
            // 이 트랜잭션이 바꾼 행은 스냅숏과 상관없이 보입니다. 커밋되면 행까지 정리되므로 커밋 전에 확인합니다.
            boolean marked = count("SELECT COUNT(*) FROM files WHERE pending_delete_at IS NOT NULL AND file_id = "
                    + lateAttachment) == 1;
            jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", w).update();
            return marked;
        }));
        await(snapshotTaken);
        // 스냅숏 뒤에 커밋되는 변경: 상대가 파일을 보내고 방을 나갑니다(탈퇴 회원만 남은 방).
        sendFile(b, room, lateAttachment);
        roomService.leave(b, room);
        proceed.countDown();
        boolean marked = withdrawing.get(WAIT_SECONDS, TimeUnit.SECONDS);
        userIds.remove(w);

        assertThat(count("SELECT COUNT(*) FROM chat_rooms WHERE room_id = " + room)).isZero();
        assertThat(marked).as("late attachment marked for deletion in the withdrawal transaction").isTrue();
        Awaitility.await().untilAsserted(() ->
                assertThat(count("SELECT COUNT(*) FROM files WHERE file_id = " + lateAttachment)).isZero());
    }

    // ---- S4: 한 그룹방에 승인 두 건이 동시에 ----

    /**
     * 가이드 모집 승인 두 건이 한 그룹방에 참여자 추가 + 시스템 메시지를 동시에 합니다. 첫 트랜잭션이 참여자를 넣은 뒤
     * 멈춘 사이 두 번째가 시작해도 교착 없이 둘 다 성공해야 하고, 두 번째로 들어온 회원은 첫 승인의 안내 메시지를
     * 미읽음으로 세지 않아야 합니다(들어오기 전 메시지).
     */
    @Test
    void concurrentApprovalsOnOneGroupRoomSucceedWithoutDeadlock() throws Exception {
        long owner = newUser("모임장");
        long first = newUser("첫째");
        long second = newUser("둘째");
        long recruitId = newRecruit(owner);
        long roomId = commands.createGroupRoom(recruitId, "동시 승인", owner);
        groupRoomIds.add(roomId);
        long welcome = commands.sendSystemMessage(roomId, "모임방이 열렸습니다");

        CountDownLatch firstAdded = new CountDownLatch(1);
        CountDownLatch firstGo = new CountDownLatch(1);
        Future<Long> approveFirst = submit(() -> transactions.execute(status -> {
            commands.addParticipant(roomId, first);
            firstAdded.countDown();
            await(firstGo);
            return commands.sendSystemMessage(roomId, "첫째님이 참여했습니다");
        }));
        await(firstAdded);
        Future<Long> approveSecond = submit(() -> transactions.execute(status -> {
            commands.addParticipant(roomId, second);
            return commands.sendSystemMessage(roomId, "둘째님이 참여했습니다");
        }));
        // 두 번째 승인이 시작해 첫 승인과 겹치도록 잠깐 둔 뒤 첫 승인을 마칩니다.
        Thread.sleep(300);
        firstGo.countDown();

        long firstNotice = approveFirst.get(WAIT_SECONDS, TimeUnit.SECONDS);
        long secondNotice = approveSecond.get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertThat(secondNotice).isGreaterThan(firstNotice);
        assertThat(lastRead(roomId, first)).isEqualTo(welcome);
        assertThat(lastRead(roomId, second)).isEqualTo(firstNotice);
        assertThat(count("SELECT last_message_id FROM chat_rooms WHERE room_id = " + roomId)).isEqualTo(secondNotice);
        assertThat(count("SELECT COUNT(*) FROM chat_participants WHERE room_id = " + roomId)).isEqualTo(3);
    }

    // ---- S7: 나가기 후 방 정리 규칙 ----

    /** 일반 1:1 방과 그룹방은 모두 나가도 남고, 상대가 탈퇴한 읽기 전용 1:1 방은 마지막 회원이 나가면 지워집니다. */
    @Test
    void onlyReadOnlyDirectRoomIsDeletedWhenTheLastMemberLeaves() throws Exception {
        long a = newUser("나감가");
        long b = newUser("나감나");
        long c = newUser("탈퇴다");

        long directRecruit = newRecruit(b);
        long direct = Long.parseLong(roomService.openDirectRoom(a, direct(b, directRecruit)).getRoomId());
        roomService.leave(a, direct);
        roomService.leave(b, direct);
        assertThat(count("SELECT COUNT(*) FROM chat_rooms WHERE room_id = " + direct)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM chat_participants WHERE room_id = " + direct)).isZero();
        // 다시 열면 같은 방에 다시 참여합니다.
        assertThat(roomService.openDirectRoom(a, direct(b, directRecruit)).getRoomId())
                .isEqualTo(Long.toString(direct));
        assertThat(count("SELECT COUNT(*) FROM chat_participants WHERE room_id = " + direct)).isEqualTo(2);

        long recruitId = newRecruit(a);
        long group = commands.createGroupRoom(recruitId, "남는 모임", a);
        groupRoomIds.add(group);
        commands.addParticipant(group, b);
        roomService.leave(a, group);
        roomService.leave(b, group);
        assertThat(count("SELECT COUNT(*) FROM chat_rooms WHERE room_id = " + group)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM chat_messages WHERE room_id = " + group
                + " AND message_type = 'LEAVE'")).isEqualTo(2);
        // 가이드 모집이 다시 참여자를 넣을 수 있습니다.
        assertThat(commands.addParticipant(group, a)).isTrue();

        long readOnly = openDirect(a, c);
        transactions.executeWithoutResult(status -> {
            withdrawal.handleWithdrawal(c);
            jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", c).update();
        });
        userIds.remove(c);
        assertThat(count("SELECT is_read_only FROM chat_rooms WHERE room_id = " + readOnly)).isEqualTo(1);
        roomService.leave(a, readOnly);
        assertThat(count("SELECT COUNT(*) FROM chat_rooms WHERE room_id = " + readOnly)).isZero();
    }

    // ---- 상대가 나가는 중의 전송 ----

    /** 상대의 나가기가 커밋되기 전에 보낸 메시지는 방 행 잠금을 기다린 뒤, 상대가 나간 것을 보고 거부해야 합니다. */
    @Test
    void messageSentWhileThePartnerIsLeavingIsRejected() throws Exception {
        long a = newUser("보냄가");
        long b = newUser("나감나");
        long room = openDirect(a, b);

        CountDownLatch left = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<?> leaving = submit(() -> {
            transactions.executeWithoutResult(status -> {
                roomService.leave(b, room);
                left.countDown();
                await(release);
            });
            return null;
        });
        await(left);
        Future<Long> sending = submit(() -> messageService.send(a, request("{\"roomId\":" + room
                + ",\"messageType\":\"TEXT\",\"content\":\"안녕\"}", ChatMessageSendRequest.class)));
        // 전송이 방 행 잠금에 닿을 때까지 잠깐 둔 뒤 나가기를 커밋합니다.
        Thread.sleep(300);
        assertThat(sending.isDone()).isFalse();
        release.countDown();
        leaving.get(WAIT_SECONDS, TimeUnit.SECONDS);

        assertThatThrownBy(() -> sending.get(WAIT_SECONDS, TimeUnit.SECONDS)).cause()
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CHAT_PARTNER_LEFT));
        assertThat(count("SELECT COUNT(*) FROM chat_messages WHERE message_type = 'TEXT' AND room_id = " + room))
                .isZero();
    }

    // ---- 읽음과 새 메시지가 겹칠 때의 미읽음 수 ----

    /** 읽음 처리가 기다리는 사이 커밋된 새 메시지도 응답의 미읽음 수에 들어갑니다. */
    @Test
    void markReadCountsMessagesCommittedWhileItWaited() throws Exception {
        long a = newUser("읽음가");
        long b = newUser("보냄나");
        long room = openGroup(a, b);
        long first = sendText(b, room);

        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<?> holder = holdParticipant(room, a, locked, release);
        await(locked);
        Future<ChatRoomResponse> reading = submit(() -> roomService.markRead(a, room,
                request("{\"lastReadMessageId\":" + first + "}", ChatReadRequest.class)));
        awaitWaitingStatements("UPDATE chat_participants", 1);
        sendText(b, room);
        release.countDown();
        holder.get(WAIT_SECONDS, TimeUnit.SECONDS);

        assertThat(reading.get(WAIT_SECONDS, TimeUnit.SECONDS).getUnreadCount()).isEqualTo(1);
    }

    /** 전송이 첨부 잠금을 기다리는 사이 상대가 읽었으면, 상대에게 보내는 미읽음 수는 새 메시지만 셉니다. */
    @Test
    void sendCountsFromTheReadPositionCommittedWhileItWaited() throws Exception {
        long a = newUser("읽음다");
        long b = newUser("보냄라");
        long room = openGroup(a, b);
        long first = sendText(b, room);
        long file = upload(b, "겹침.txt");
        pushed.clear();

        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<?> holder = submit(() -> {
            transactions.executeWithoutResult(status -> {
                jdbc.sql("SELECT file_id FROM files WHERE file_id = :id FOR UPDATE").param("id", file)
                        .query(Long.class).single();
                locked.countDown();
                await(release);
            });
            return null;
        });
        await(locked);
        Future<?> sending = submit(() -> {
            sendFile(b, room, file);
            return null;
        });
        awaitWaitingStatements("SELECT file_id", 1);
        roomService.markRead(a, room, request("{\"lastReadMessageId\":" + first + "}", ChatReadRequest.class));
        release.countDown();
        holder.get(WAIT_SECONDS, TimeUnit.SECONDS);
        sending.get(WAIT_SECONDS, TimeUnit.SECONDS);

        ChatBroadcastEvent sent = pushed.stream().filter(event -> event.getMessage() != null).findFirst().orElseThrow();
        assertThat(sent.getRoomUpdates().get(a).getUnreadCount()).isEqualTo(1);
    }

    // ---- 마지막 메시지 조회 ----

    /** 방 이력이 길어도 요약은 뒤쪽 몇 행만 읽습니다. LEAVE만 있거나 메시지가 없는 방, 방금 들어온 회원의 결과도 봅니다. */
    @Test
    void summaryDoesNotReadTheWholeRoom() throws Exception {
        long a = newUser("요약가");
        long b = newUser("요약나");
        long room = openDirect(a, b);
        ChatRoomResponse empty = onlyRoom(a);
        assertThat(empty.getLastMessage()).isNull();
        assertThat(empty.getUnreadCount()).isZero();

        roomService.leave(b, room);
        ChatRoomResponse onlyLeave = onlyRoom(a);
        assertThat(onlyLeave.getLastMessage()).isNull();
        assertThat(onlyLeave.getUnreadCount()).isZero();
        roomService.openDirectRoom(a, direct(b, recruitIds.getLast()));
        assertThat(onlyRoom(b).getLastMessage()).isNull();

        jdbc.sql("""
                INSERT INTO chat_messages (room_id, sender_id, message_type, content)
                WITH RECURSIVE n (i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 900)
                SELECT :room, :sender, 'TEXT', CONCAT('글', i) FROM n
                """).param("room", room).param("sender", b).update();
        long last = count("SELECT MAX(message_id) FROM chat_messages WHERE room_id = " + room);
        jdbc.sql("UPDATE chat_rooms SET last_message_id = :id WHERE room_id = :room").param("id", last)
                .param("room", room).update();
        assertThat(onlyRoom(a).getUnreadCount()).isEqualTo(900);
        roomService.markRead(a, room, request("{\"lastReadMessageId\":" + last + "}", ChatReadRequest.class));
        roomService.leave(b, room);

        // 같은 연결의 읽은 행 수를 앞뒤로 비교합니다.
        long read = transactions.execute(status -> {
            long before = handlerReads();
            ChatRoomResponse summary = onlyRoom(a);
            assertThat(summary.getLastMessage().getMessageId()).isEqualTo(Long.toString(last));
            assertThat(summary.getUnreadCount()).isZero();
            return handlerReads() - before;
        });
        assertThat(read).isLessThan(100);

        // 실제로 실행하는 문장의 계획: 마지막 메시지는 인덱스를 뒤에서부터 읽고, 정렬하지 않습니다.
        BoundSql sql = sqlSessions.getConfiguration().getMappedStatement("com.masil.chat.dao.ChatRoomDao.findSummaries")
                .getBoundSql(Map.of("roomId", room));
        String plan = jdbc.sql("EXPLAIN FORMAT=TREE " + sql.getSql()).param(1, room).query(String.class).single();
        assertThat(plan).containsPattern("Index lookup on x using idx_chat_messages_room_message .*\\(reverse\\)")
                .doesNotContain("Sort: x.");

        // 방금 다시 들어온 회원은 앞선 메시지를 미읽음으로 세지 않지만 마지막 메시지는 봅니다.
        roomService.openDirectRoom(a, direct(b, recruitIds.getLast()));
        assertThat(onlyRoom(b).getUnreadCount()).isZero();
        assertThat(onlyRoom(b).getLastMessage().getMessageId()).isEqualTo(Long.toString(last));
    }

    // ---- helpers ----

    private ChatRoomResponse onlyRoom(long userId) {
        return roomService.getMyRooms(userId).getFirst();
    }

    private long handlerReads() {
        return jdbc.sql("SHOW SESSION STATUS LIKE 'Handler_read%'").query((rs, row) -> rs.getLong(2)).list().stream()
                .mapToLong(Long::longValue).sum();
    }

    private Future<?> holdParticipant(long room, long userId, CountDownLatch locked, CountDownLatch release) {
        return submit(() -> {
            transactions.executeWithoutResult(status -> {
                jdbc.sql("SELECT user_id FROM chat_participants WHERE room_id = :room AND user_id = :user FOR UPDATE")
                        .param("room", room).param("user", userId).query(Long.class).single();
                locked.countDown();
                await(release);
            });
            return null;
        });
    }

    /** 1:1 방은 보낼 때 상대의 참여자 행도 잠가 읽음 처리와 줄을 서므로, 겹치게 하려면 그룹방을 씁니다. */
    private long openGroup(long ownerId, long memberId) {
        long room = commands.createGroupRoom(newRecruit(ownerId), "겹침 모임", ownerId);
        groupRoomIds.add(room);
        commands.addParticipant(room, memberId);
        return room;
    }

    private long sendText(long senderId, long roomId) {
        return messageService.send(senderId, request("{\"roomId\":" + roomId
                + ",\"messageType\":\"TEXT\",\"content\":\"안녕\"}", ChatMessageSendRequest.class));
    }

    private long newUser(String nickname) {
        LocalDateTime now = LocalDateTime.now();
        long id = users.signUp("google", UUID.randomUUID().toString(), nickname, now, now).getUserId();
        userIds.add(id);
        return id;
    }

    private long newRecruit(long guideId) {
        long id = ChatFixtures.insertRecruit(jdbc, guideId, "채팅 동시성 모집");
        recruitIds.add(id);
        return id;
    }

    /** targetUserId가 쓴 새 모집 글로 1:1 방을 엽니다(부를 때마다 다른 방). */
    private long openDirect(long userId, long targetUserId) {
        return Long.parseLong(roomService.openDirectRoom(userId, direct(targetUserId, newRecruit(targetUserId)))
                .getRoomId());
    }

    private static ChatDirectRoomRequest direct(long targetUserId, long recruitId) {
        return request("{\"targetUserId\":" + targetUserId + ",\"recruitId\":" + recruitId + "}",
                ChatDirectRoomRequest.class);
    }

    private long upload(long userId, String filename) {
        long fileId = Long.parseLong(fileService.upload(userId, FileDomainType.CHAT,
                new MockMultipartFile("file", filename, "text/plain", "chat".getBytes(StandardCharsets.UTF_8)))
                .getFileId());
        fileIds.add(fileId);
        return fileId;
    }

    private void sendFile(long senderId, long roomId, long fileId) {
        messageService.send(senderId, request("{\"roomId\":" + roomId + ",\"messageType\":\"FILE\",\"fileId\":"
                + fileId + "}", ChatMessageSendRequest.class));
    }

    private long lastRead(long roomId, long userId) {
        return count("SELECT last_read_message_id FROM chat_participants WHERE room_id = " + roomId
                + " AND user_id = " + userId);
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    private <T> Future<T> submit(Callable<T> task) {
        return pool.submit(task);
    }

    /** 다른 연결이 sqlPrefix로 시작하는 문장을 실행 중(잠금 대기 포함)인 수가 count가 될 때까지 기다립니다. */
    private void awaitWaitingStatements(String sqlPrefix, int count) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
        while (true) {
            long running = jdbc.sql("SHOW FULL PROCESSLIST").query((rs, rowNum) -> rs.getString("Info")).list()
                    .stream().filter(info -> info != null && info.strip().startsWith(sqlPrefix)).count();
            if (running >= count) {
                return;
            }
            assertThat(System.nanoTime()).as("waiting statements: " + sqlPrefix).isLessThan(deadline);
            Thread.sleep(20);
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Latch timed out");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    private static Path createUploadDir() {
        try {
            return Files.createTempDirectory("masil-chat-concurrency-test");
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** 화면으로 보낼 내용을 모읍니다. */
    static class Pushed {
        @EventListener
        void add(ChatBroadcastEvent event) {
            pushed.add(event);
        }
    }
}
