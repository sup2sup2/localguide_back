package com.masil.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import com.masil.admin.dto.AdminHideResponse;
import com.masil.admin.service.AdminContentService;
import com.masil.auth.service.AuthService;
import com.masil.chat.ChatFixtures;
import com.masil.chat.service.ChatRoomCommandService;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.user.service.UserService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 관리자 대시보드(F901) API를 실제 서버·MySQL로 돌려 봅니다. 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다.
 * TourAPI 키를 비워 두므로 수동 동기화는 실제 호출 없이 409가 됩니다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=",
        "masil.tour-api.key="})
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
class AdminApiTest {
    private static final String CANCEL_MESSAGE = "모집이 취소되었습니다";

    @LocalServerPort
    int port;

    @Autowired
    UserService users;

    @Autowired
    AuthService sessions;

    @Autowired
    ChatRoomCommandService chatRooms;

    @Autowired
    AdminContentService contentService;

    @Autowired
    TransactionTemplate transactions;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    ObjectMapper json;

    private final HttpClient http = HttpClient.newHttpClient();
    private final List<Long> userIds = new ArrayList<>();
    private final List<Long> recruitIds = new ArrayList<>();
    private final List<Long> roomIds = new ArrayList<>();
    private final List<Long> syncIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        // 모집 글을 지우면 채팅방의 recruit_id가 NULL이 되므로 방은 ID로 따로 지웁니다.
        roomIds.forEach(id -> jdbc.sql("DELETE FROM chat_rooms WHERE room_id = :id").param("id", id).update());
        ChatFixtures.deleteRecruits(jdbc, recruitIds);
        syncIds.forEach(id -> jdbc.sql("DELETE FROM tour_sync_logs WHERE sync_id = :id").param("id", id).update());
        userIds.forEach(id -> jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", id).update());
    }

    @Test
    void userListSearchesNicknameAndVerificationStatus() throws Exception {
        String admin = token(newAdmin());
        String name = "검색" + suffix();
        long verified = newUser(name + "가");
        long expired = newUser(name + "나");
        long none = newUser(name + "다");
        verifyRegion(verified, LocalDateTime.now().plusDays(1));
        verifyRegion(expired, LocalDateTime.now().minusMinutes(1));

        String path = "/api/v1/admin/users?nickname=" + URLEncoder.encode(name, StandardCharsets.UTF_8);
        JsonNode all = data(send("GET", path, admin));
        assertThat(all.path("totalElements").asLong()).isEqualTo(3);
        assertThat(all.path("page").asInt()).isEqualTo(1);
        assertThat(all.path("size").asInt()).isEqualTo(12);
        assertThat(all.path("totalPages").asLong()).isEqualTo(1);
        // 가입 최신순입니다.
        assertThat(ids(all)).containsExactly(Long.toString(none), Long.toString(expired), Long.toString(verified));
        JsonNode verifiedRow = all.path("content").path(2);
        assertThat(verifiedRow.path("verificationStatus").asString()).isEqualTo("VERIFIED");
        assertThat(verifiedRow.path("provider").asString()).isEqualTo("GOOGLE");
        assertThat(verifiedRow.path("role").asString()).isEqualTo("USER");
        assertThat(verifiedRow.path("verification").path("regionCode").asString()).isEqualTo("11110");
        assertThat(verifiedRow.path("verification").path("regionName").asString()).isEqualTo("서울특별시 종로구");
        assertThat(all.path("content").path(0).path("verification").isNull()).isTrue();

        assertThat(ids(data(send("GET", path + "&verificationStatus=VERIFIED", admin))))
                .containsExactly(Long.toString(verified));
        assertThat(ids(data(send("GET", path + "&verificationStatus=EXPIRED", admin))))
                .containsExactly(Long.toString(expired));
        assertThat(ids(data(send("GET", path + "&verificationStatus=NONE", admin))))
                .containsExactly(Long.toString(none));
        JsonNode second = data(send("GET", path + "&page=2&size=2", admin));
        assertThat(ids(second)).containsExactly(Long.toString(verified));
        assertThat(second.path("totalPages").asLong()).isEqualTo(2);
        // LIKE 특수문자는 글자 그대로 찾습니다.
        assertThat(data(send("GET", "/api/v1/admin/users?nickname=%25", admin)).path("totalElements").asLong())
                .isZero();

        assertError(send("GET", path + "&verificationStatus=verified", admin), 400, "INVALID_PAGE_REQUEST");
        assertError(send("GET", path + "&size=51", admin), 400, "INVALID_PAGE_REQUEST");
        assertError(send("GET", path, token(newUser("일반" + suffix()))), 403, "FORBIDDEN");
    }

    @Test
    void forcedWithdrawalAndVerificationRevoke() throws Exception {
        long adminId = newAdmin();
        String admin = token(adminId);
        long otherAdmin = newAdmin();
        long target = newUser("탈퇴" + suffix());
        verifyRegion(target, LocalDateTime.now().plusDays(1));
        long recruitId = recruit(target, LocalDateTime.now().plusDays(7));
        long roomId = chatRooms.createGroupRoom(recruitId, "모임", target);
        roomIds.add(roomId);

        String verification = "/api/v1/admin/users/" + target + "/local-verification";
        data(send("DELETE", verification, admin));
        assertThat(count("SELECT COUNT(*) FROM local_verifications WHERE user_id = " + target)).isZero();
        assertError(send("DELETE", verification, admin), 404, "NOT_FOUND");

        assertError(send("DELETE", "/api/v1/admin/users/" + adminId, admin), 409, "ADMIN_ACCOUNT_PROTECTED");
        assertError(send("DELETE", "/api/v1/admin/users/" + otherAdmin, admin), 409, "ADMIN_ACCOUNT_PROTECTED");
        assertThat(count("SELECT COUNT(*) FROM users WHERE user_id IN (" + adminId + ", " + otherAdmin + ")"))
                .isEqualTo(2);

        // 일반 탈퇴와 같이 모임 전 모집 글의 방에 취소를 알리고 회원과 글을 지웁니다.
        data(send("DELETE", "/api/v1/admin/users/" + target, admin));
        assertThat(count("SELECT COUNT(*) FROM users WHERE user_id = " + target)).isZero();
        assertThat(count("SELECT COUNT(*) FROM guide_recruits WHERE recruit_id = " + recruitId)).isZero();
        assertThat(systemMessages(roomId)).containsExactly(CANCEL_MESSAGE);
        assertError(send("DELETE", "/api/v1/admin/users/" + target, admin), 404, "NOT_FOUND");
        assertError(send("DELETE", "/api/v1/admin/users/" + target + "/local-verification", admin), 404,
                "NOT_FOUND");
    }

    @Test
    void hidingKeepsUpdatedAtAndHiddenContentIsHiddenFromOthers() throws Exception {
        String admin = token(newAdmin());
        long author = newUser("작성" + suffix());
        long postId = post(author);
        long commentId = comment(postId, author);
        long recruitId = recruit(author, LocalDateTime.now().plusDays(7));
        jdbc.sql("UPDATE local_posts SET updated_at = '2026-01-01 00:00:00' WHERE post_id = :id")
                .param("id", postId).update();

        JsonNode hidden = data(hide("post/" + postId, admin, true));
        assertThat(hidden.path("contentType").asString()).isEqualTo("post");
        assertThat(hidden.path("id").asString()).isEqualTo(Long.toString(postId));
        assertThat(hidden.path("hidden").asBoolean()).isTrue();
        assertError(send("GET", "/api/v1/local-posts/" + postId, null), 404, "NOT_FOUND");
        assertThat(jdbc.sql("SELECT updated_at FROM local_posts WHERE post_id = :id").param("id", postId)
                .query(LocalDateTime.class).single()).isEqualTo(LocalDateTime.of(2026, 1, 1, 0, 0));
        // 이미 그 상태면 바꾸지 않고 그대로 답합니다. 두 관리자가 함께 숨겨도 다시 공개되지 않습니다.
        assertThat(data(hide("post/" + postId, admin, true)).path("hidden").asBoolean()).isTrue();
        assertError(send("GET", "/api/v1/local-posts/" + postId, null), 404, "NOT_FOUND");
        for (String body : List.of("", "{}", "null", "{\"hidden\":null}", "{\"hidden\":\"maybe\"}")) {
            assertError(hide("post/" + postId, admin, body), 400, "INVALID_REQUEST");
        }
        assertError(send("PATCH", "/api/v1/admin/contents/post/" + postId + "/hide", admin), 400, "INVALID_REQUEST");
        assertThat(data(hide("post/" + postId, admin, false)).path("hidden").asBoolean()).isFalse();
        data(send("GET", "/api/v1/local-posts/" + postId, null));

        assertThat(data(hide("comment/" + commentId, admin, true))
                .path("hidden").asBoolean()).isTrue();
        assertThat(data(send("GET", "/api/v1/local-posts/" + postId + "/comments", null)).size()).isZero();
        assertThat(data(hide("recruit/" + recruitId, admin, true))
                .path("hidden").asBoolean()).isTrue();
        assertError(send("GET", "/api/v1/guide-recruits/" + recruitId, null), 404, "NOT_FOUND");

        assertError(hide("course/" + postId, admin, true), 400,
                "INVALID_REQUEST");
        assertError(hide("post/" + Long.MAX_VALUE, admin, true), 404,
                "NOT_FOUND");
        assertError(hide("post/" + postId, token(author), true), 403,
                "FORBIDDEN");
    }

    @Test
    void permanentDeletion() throws Exception {
        String admin = token(newAdmin());
        long author = newUser("삭제" + suffix());
        long postId = post(author);
        long commentId = comment(postId, author);
        jdbc.sql("""
                INSERT INTO comments (post_id, user_id, parent_comment_id, content)
                VALUES (:postId, :userId, :parent, '답글')
                """).param("postId", postId).param("userId", author).param("parent", commentId).update();
        long reply = count("SELECT MAX(comment_id) FROM comments WHERE post_id = " + postId);

        data(send("DELETE", "/api/v1/admin/contents/comment/" + commentId, admin));
        assertThat(count("SELECT COUNT(*) FROM comments WHERE comment_id IN (" + commentId + ", " + reply + ")"))
                .isZero();
        data(send("DELETE", "/api/v1/admin/contents/post/" + postId, admin));
        assertThat(count("SELECT COUNT(*) FROM local_posts WHERE post_id = " + postId)).isZero();
        assertError(send("DELETE", "/api/v1/admin/contents/post/" + postId, admin), 404, "NOT_FOUND");

        // 모임 전 글: 연결된 방에 취소를 알리고 지우며, 방은 남고 연결만 끊깁니다.
        long upcoming = recruit(author, LocalDateTime.now().plusDays(7));
        long roomId = chatRooms.createGroupRoom(upcoming, "모임", author);
        roomIds.add(roomId);
        data(send("DELETE", "/api/v1/admin/contents/recruit/" + upcoming, admin));
        assertThat(count("SELECT COUNT(*) FROM guide_recruits WHERE recruit_id = " + upcoming)).isZero();
        assertThat(systemMessages(roomId)).containsExactly(CANCEL_MESSAGE);
        assertThat(count("SELECT COUNT(*) FROM chat_rooms WHERE room_id = " + roomId + " AND recruit_id IS NULL"))
                .isEqualTo(1);

        // 모임이 지난 글은 알리지 않고 지웁니다.
        long past = recruit(author, LocalDateTime.now().minusDays(1));
        long pastRoom = chatRooms.createGroupRoom(past, "지난 모임", author);
        roomIds.add(pastRoom);
        data(send("DELETE", "/api/v1/admin/contents/recruit/" + past, admin));
        assertThat(count("SELECT COUNT(*) FROM guide_recruits WHERE recruit_id = " + past)).isZero();
        assertThat(systemMessages(pastRoom)).isEmpty();

        assertError(send("DELETE", "/api/v1/admin/contents/recruit/" + past, admin), 404, "NOT_FOUND");
        assertError(send("DELETE", "/api/v1/admin/contents/like/1", admin), 400, "INVALID_REQUEST");
    }

    @Test
    void hiddenContentsAreListedNewestFirstByType() throws Exception {
        String admin = token(newAdmin());
        String nickname = "숨김" + suffix();
        long author = newUser(nickname);
        long firstPost = post(author);
        long secondPost = post(author);
        long visiblePost = post(author);
        long commentId = comment(visiblePost, author);
        long recruitId = recruit(author, LocalDateTime.now().plusDays(7));
        String base = "/api/v1/admin/contents/";
        long postsBefore = data(send("GET", base + "post/hidden", admin)).path("totalElements").asLong();
        for (String target : List.of("post/" + firstPost, "post/" + secondPost, "comment/" + commentId,
                "recruit/" + recruitId)) {
            data(hide(target, admin, true));
        }

        JsonNode posts = data(send("GET", base + "post/hidden?page=1&size=2", admin));
        assertThat(ids(posts, "id")).containsExactly(Long.toString(secondPost), Long.toString(firstPost));
        assertThat(posts.path("totalElements").asLong()).isEqualTo(postsBefore + 2);
        assertThat(posts.path("page").asInt()).isEqualTo(1);
        assertThat(posts.path("size").asInt()).isEqualTo(2);
        assertThat(posts.path("totalPages").asLong()).isEqualTo((postsBefore + 3) / 2);
        assertThat(ids(data(send("GET", base + "post/hidden?page=2&size=1", admin)), "id"))
                .containsExactly(Long.toString(firstPost));
        JsonNode post = posts.path("content").path(0);
        assertThat(post.path("contentType").asString()).isEqualTo("post");
        assertThat(post.path("id").isString()).isTrue();
        assertThat(post.path("title").asString()).isEqualTo("[테스트] 관리자");
        assertThat(post.path("postId").isNull()).isTrue();
        assertThat(post.path("content").isNull()).isTrue();
        assertThat(post.path("authorId").asString()).isEqualTo(Long.toString(author));
        assertThat(post.path("authorNickname").asString()).isEqualTo(nickname);
        assertThat(post.path("createdAt").isNull()).isFalse();

        JsonNode comment = data(send("GET", base + "comment/hidden", admin)).path("content").path(0);
        assertThat(comment.path("contentType").asString()).isEqualTo("comment");
        assertThat(comment.path("id").asString()).isEqualTo(Long.toString(commentId));
        assertThat(comment.path("postId").asString()).isEqualTo(Long.toString(visiblePost));
        assertThat(comment.path("content").asString()).isEqualTo("댓글");
        assertThat(comment.path("title").isNull()).isTrue();
        JsonNode recruit = data(send("GET", base + "recruit/hidden", admin)).path("content").path(0);
        assertThat(recruit.path("contentType").asString()).isEqualTo("recruit");
        assertThat(recruit.path("id").asString()).isEqualTo(Long.toString(recruitId));
        assertThat(recruit.path("title").asString()).isEqualTo("[테스트] 관리자 모집");
        assertThat(recruit.path("postId").isNull()).isTrue();

        // 다시 공개하면 빠집니다.
        data(hide("post/" + secondPost, admin, false));
        assertThat(ids(data(send("GET", base + "post/hidden", admin)), "id")).doesNotContain(Long.toString(secondPost))
                .contains(Long.toString(firstPost));

        assertError(send("GET", base + "course/hidden", admin), 400, "INVALID_REQUEST");
        assertError(send("GET", base + "post/hidden?size=51", admin), 400, "INVALID_PAGE_REQUEST");
        assertError(send("GET", base + "post/hidden?page=0", admin), 400, "INVALID_PAGE_REQUEST");
        assertError(send("GET", base + "post/hidden", token(author)), 403, "FORBIDDEN");
        assertError(send("GET", base + "post/hidden", null), 401, "UNAUTHORIZED");
    }

    /**
     * 다른 트랜잭션이 소속 글을 잠근 채 댓글을 바꾸는 동안 관리자 요청이 글 잠금을 기다리게 해 순서를 고정합니다.
     * 기다린 뒤에는 처음 읽은 값(1차 캐시·스냅숏)이 아니라 커밋된 최신 값을 봐야 합니다.
     */
    @Test
    void commentActionsSeeChangesCommittedWhileWaitingForThePostLock() throws Exception {
        long adminId = newAdmin();
        long author = newUser("동시" + suffix());
        long postId = post(author);
        long toggled = comment(postId, author);
        long removed = comment(postId, author);

        // 기다리는 사이 다른 관리자가 먼저 숨겼어도 숨김 요청은 숨김으로 끝납니다.
        AdminHideResponse result = whilePostLocked(postId,
                () -> jdbc.sql("UPDATE comments SET is_hidden = 1 WHERE comment_id = :id").param("id", toggled).update(),
                () -> contentService.setHidden(adminId, "comment", toggled, true));
        assertThat(result.isHidden()).isTrue();
        assertThat(count("SELECT is_hidden FROM comments WHERE comment_id = " + toggled)).isEqualTo(1);

        // 기다리는 사이 지워졌으면 숨김도 삭제도 404입니다.
        assertThatThrownBy(() -> whilePostLocked(postId,
                () -> jdbc.sql("DELETE FROM comments WHERE comment_id = :id").param("id", removed).update(),
                () -> contentService.setHidden(adminId, "comment", removed, true))).cause()
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> whilePostLocked(postId,
                () -> jdbc.sql("DELETE FROM comments WHERE comment_id = :id").param("id", toggled).update(),
                () -> {
                    contentService.delete(adminId, "comment", toggled);
                    return null;
                })).cause()
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    void tourSyncLogsAndRunWithoutKey() throws Exception {
        String admin = token(newAdmin());
        LocalDateTime future = LocalDateTime.of(2099, 1, 1, 3, 0);
        long older = syncLog("INITIAL", null, future);
        long newer = syncLog("MANUAL", "20990101", future.plusMinutes(5));

        JsonNode page = data(send("GET", "/api/v1/admin/tour-sync/logs?size=2", admin));
        assertThat(page.path("size").asInt()).isEqualTo(2);
        assertThat(ids(page, "syncId")).containsExactly(Long.toString(newer), Long.toString(older));
        JsonNode first = page.path("content").path(0);
        assertThat(first.path("syncType").asString()).isEqualTo("MANUAL");
        assertThat(first.path("targetDate").asString()).isEqualTo("20990101");
        assertThat(first.path("status").asString()).isEqualTo("SUCCESS");
        assertThat(first.path("insertedCount").asInt()).isEqualTo(3);
        assertThat(first.path("updatedCount").asInt()).isEqualTo(2);
        assertThat(first.path("hiddenCount").asInt()).isEqualTo(1);
        assertThat(page.path("content").path(1).path("targetDate").isNull()).isTrue();
        assertThat(page.path("totalElements").asLong()).isGreaterThanOrEqualTo(2);
        assertError(send("GET", "/api/v1/admin/tour-sync/logs?page=0", admin), 400, "INVALID_PAGE_REQUEST");

        long before = count("SELECT COUNT(*) FROM tour_sync_logs");
        assertError(send("POST", "/api/v1/admin/tour-sync/run", admin), 409, "TOUR_SYNC_UNAVAILABLE");
        assertThat(count("SELECT COUNT(*) FROM tour_sync_logs")).isEqualTo(before);
    }

    // ---- 도우미 ----

    /** 글 행을 잠근 트랜잭션 안에서 change를 하고, action이 그 잠금을 기다리는 것을 확인한 뒤 커밋합니다. */
    private <T> T whilePostLocked(long postId, Runnable change, Callable<T> action) throws Exception {
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            Future<T> waiting = transactions.execute(status -> {
                jdbc.sql("SELECT post_id FROM local_posts WHERE post_id = :id FOR UPDATE").param("id", postId)
                        .query(Long.class).single();
                change.run();
                Future<T> submitted = pool.submit(action);
                awaitPostLockWait();
                return submitted;
            });
            return waiting.get(15, TimeUnit.SECONDS);
        }
    }

    private void awaitPostLockWait() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (jdbc.sql("SHOW FULL PROCESSLIST").query((rs, rowNum) -> rs.getString("Info")).list().stream()
                .noneMatch(info -> info != null && info.contains("FROM local_posts")
                        && info.stripTrailing().endsWith("FOR UPDATE"))) {
            assertThat(System.nanoTime()).as("admin request waiting for the post lock").isLessThan(deadline);
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(20));
        }
    }

    private long newUser(String nickname) {
        LocalDateTime now = LocalDateTime.now();
        long id = users.signUp("google", UUID.randomUUID().toString(), nickname, now, now).getUserId();
        userIds.add(id);
        return id;
    }

    private long newAdmin() {
        long id = newUser("관리" + suffix());
        jdbc.sql("UPDATE users SET role = 'ADMIN' WHERE user_id = :id").param("id", id).update();
        return id;
    }

    /** 닉네임 뒤에 붙이는 무작위 영문 소문자 5자입니다. */
    private static String suffix() {
        return ThreadLocalRandom.current().ints(5, 'a', 'z' + 1)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
    }

    private void verifyRegion(long userId, LocalDateTime expiresAt) {
        jdbc.sql("""
                REPLACE INTO local_verifications (user_id, region_code, verified_at, expires_at)
                VALUES (:userId, '11110', :verifiedAt, :expiresAt)
                """).param("userId", userId).param("verifiedAt", expiresAt.minusDays(90))
                .param("expiresAt", expiresAt).update();
    }

    private long post(long userId) {
        jdbc.sql("""
                INSERT INTO local_posts (user_id, region_code, post_type, content_type_id, title, content)
                VALUES (:userId, '11110', 'PLACE', 39, '[테스트] 관리자', '본문')
                """).param("userId", userId).update();
        return count("SELECT MAX(post_id) FROM local_posts WHERE user_id = " + userId);
    }

    private long comment(long postId, long userId) {
        jdbc.sql("INSERT INTO comments (post_id, user_id, content) VALUES (:postId, :userId, '댓글')")
                .param("postId", postId).param("userId", userId).update();
        return count("SELECT MAX(comment_id) FROM comments WHERE post_id = " + postId);
    }

    private long recruit(long userId, LocalDateTime meetingAt) {
        long id = ChatFixtures.insertRecruit(jdbc, userId, "[테스트] 관리자 모집");
        jdbc.sql("UPDATE guide_recruits SET meeting_at = :meetingAt WHERE recruit_id = :id")
                .param("meetingAt", meetingAt.withNano(0)).param("id", id).update();
        recruitIds.add(id);
        return id;
    }

    private long syncLog(String type, String targetDate, LocalDateTime startedAt) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO tour_sync_logs (sync_type, target_date, status, inserted_count, updated_count,
                                            hidden_count, started_at, finished_at)
                VALUES (:type, :targetDate, 'SUCCESS', 3, 2, 1, :startedAt, :startedAt)
                """).param("type", type).param("targetDate", targetDate).param("startedAt", startedAt)
                .update(key, "sync_id");
        long id = key.getKey().longValue();
        syncIds.add(id);
        return id;
    }

    private List<String> systemMessages(long roomId) {
        return jdbc.sql("SELECT content FROM chat_messages WHERE room_id = :id AND message_type = 'SYSTEM' "
                + "ORDER BY message_id").param("id", roomId).query(String.class).list();
    }

    private List<String> ids(JsonNode page) {
        return ids(page, "userId");
    }

    private static List<String> ids(JsonNode page, String field) {
        List<String> ids = new ArrayList<>();
        page.path("content").forEach(row -> ids.add(row.path(field).asString()));
        return ids;
    }

    private String token(long userId) {
        return sessions.open(userId).getAccessToken();
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    private HttpResponse<String> hide(String target, String token, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/admin/contents/" + target
                + "/hide")).header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                .method("PATCH", HttpRequest.BodyPublishers.ofString(body));
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> hide(String target, String token, boolean hidden) throws Exception {
        return hide(target, token, "{\"hidden\":" + hidden + "}");
    }

    private HttpResponse<String> send(String method, String path, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .method(method, HttpRequest.BodyPublishers.noBody());
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode data(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        JsonNode body = json.readTree(response.body());
        assertThat(body.path("success").asBoolean()).isTrue();
        assertThat(body.path("code").asString()).isEqualTo("OK");
        return body.path("data");
    }

    private void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        JsonNode body = json.readTree(response.body());
        assertThat(body.path("success").asBoolean()).isFalse();
        assertThat(body.path("code").asString()).isEqualTo(code);
    }
}
