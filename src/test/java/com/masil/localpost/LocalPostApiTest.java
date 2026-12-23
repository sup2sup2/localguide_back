package com.masil.localpost;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.masil.auth.service.AuthService;
import com.masil.chat.ChatFixtures;
import com.masil.file.ImageSamples;
import com.masil.file.domain.FileDomainType;
import com.masil.file.service.FileService;
import com.masil.localpost.service.LikeService;
import com.masil.user.service.UserService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 추천 글 등록·상세·수정·삭제와 댓글·좋아요를 실제 서버·MySQL로 돌려 봅니다. 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties =
        "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=")
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
class LocalPostApiTest {
    private static final Path UPLOAD_DIR = createUploadDir();

    @LocalServerPort
    int port;

    @Autowired
    UserService users;

    @Autowired
    AuthService sessions;

    @Autowired
    FileService fileService;

    @Autowired
    LikeService likeService;

    @Autowired
    PlatformTransactionManager transactions;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    ObjectMapper json;

    private final HttpClient http = HttpClient.newHttpClient();
    private final List<Long> userIds = new ArrayList<>();
    private final List<Long> fileIds = new ArrayList<>();
    private final List<Long> roomIds = new ArrayList<>();

    @DynamicPropertySource
    static void uploadDir(DynamicPropertyRegistry registry) {
        registry.add("masil.file.upload-dir", UPLOAD_DIR::toString);
    }

    @AfterEach
    void cleanUp() {
        // 글·코스·사진 연결은 회원을 지울 때 함께 지워지고, 채팅방과 파일 행은 남으므로 따로 지웁니다.
        roomIds.forEach(id -> jdbc.sql("DELETE FROM chat_rooms WHERE room_id = :id").param("id", id).update());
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

    @Test
    void verifiedLocalCreatesPlaceAndCoursePosts() throws Exception {
        String path = "/api/v1/local-posts";
        long ownerId = newUser();
        String owner = token(ownerId);
        verifyRegion(ownerId, "11110", LocalDateTime.now().plusDays(1));
        long first = upload(ownerId);
        long second = upload(ownerId);

        // 장소 추천을 등록하면 상세와 통합 목록에 바로 보입니다.
        String place = withRegion(body("새 글", "서울 종로구 사직로 1", second, first));
        String postId = data(send("POST", path, owner, place)).path("postId").asString();
        JsonNode detail = data(send("GET", path + "/" + postId, null, null));
        assertThat(detail.path("title").asString()).isEqualTo("새 글");
        assertThat(detail.path("regionCode").asString()).isEqualTo("11110");
        assertThat(detail.path("place").path("placeName").asString()).isEqualTo("작은 식탁");
        assertThat(detail.path("likeCount").asInt()).isZero();
        assertThat(imageIds(detail)).containsExactly(Long.toString(second), Long.toString(first));
        JsonNode list = data(send("GET", "/api/v1/contents?source=LOCAL&sigunguCode=11110&sidoCode=11", null, null));
        assertThat(list.path("content").path(0).path("id").asString()).isEqualTo(postId);
        assertThat(list.path("content").path(0).path("thumbnailUrl").asString())
                .isEqualTo("/api/v1/files/" + second + "/download");
        assertThat(list.path("content").path(0).path("commentCount").asInt()).isZero();

        // 코스 추천을 등록하면 연결한 코스가 공개됩니다.
        long courseId = insertCourse(ownerId, "내 코스");
        assertError(send("GET", "/api/v1/courses/" + courseId, null, null), 404, "NOT_FOUND");
        String course = "{\"postType\":\"COURSE\",\"regionCode\":\"11110\",\"title\":\"코스 글\",\"content\":\"본문\",\"courseId\":\"%d\"}";
        String coursePostId = data(send("POST", path, owner, course.formatted(courseId))).path("postId").asString();
        detail = data(send("GET", path + "/" + coursePostId, null, null));
        assertThat(detail.path("contentTypeId").asInt()).isEqualTo(25);
        assertThat(detail.path("course").path("title").asString()).isEqualTo("내 코스");
        assertThat(send("GET", "/api/v1/courses/" + courseId, null, null).statusCode()).isEqualTo(200);

        // 실패하면 글이 남지 않습니다. 마지막 요청은 글을 넣은 뒤 사진 검사에서 실패합니다.
        String other = token(newUser());
        long otherId = userIds.getLast();
        assertError(send("POST", path, null, place), 401, "UNAUTHORIZED");
        String unverified = withRegion(body("미인증", "서울 종로구 사직로 1"));
        assertError(send("POST", path, other, unverified), 403, "LOCAL_VERIFICATION_REQUIRED");
        verifyRegion(otherId, "11140", LocalDateTime.now().plusDays(1));
        assertError(send("POST", path, other, unverified), 403, "LOCAL_VERIFICATION_REQUIRED");
        verifyRegion(otherId, "11110", LocalDateTime.now().minusMinutes(1));
        assertError(send("POST", path, other, unverified), 403, "LOCAL_VERIFICATION_REQUIRED");
        assertError(send("POST", path, owner, withRegion(body("다른 지역", "부산 영도구 전망로 24"))), 400,
                "PLACE_REGION_MISMATCH");
        assertError(send("POST", path, owner, body("지역 없음", "서울 종로구 사직로 1")), 400, "INVALID_REQUEST");
        assertError(send("POST", path, owner, place), 400, "INVALID_REQUEST");
        assertThat(count("SELECT COUNT(*) FROM local_posts WHERE user_id = " + ownerId)).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM local_posts WHERE user_id = " + otherId)).isZero();
    }

    @Test
    void placePostLifecycle() throws Exception {
        long ownerId = newUser();
        String owner = token(ownerId);
        String other = token(newUser());
        long postId = insertPost(ownerId, "PLACE", null);
        String path = "/api/v1/local-posts/" + postId;
        long first = upload(ownerId);
        long second = upload(ownerId);
        long third = upload(ownerId);
        String firstPhoto = "/api/v1/files/" + first + "/download";

        // 아직 글에 붙이지 않은 사진은 업로더만 받을 수 있습니다.
        assertThat(send("GET", firstPhoto, owner, null).statusCode()).isEqualTo(200);
        assertError(send("GET", firstPhoto, other, null), 404, "FILE_NOT_FOUND");
        assertError(send("GET", firstPhoto, null, null), 404, "FILE_NOT_FOUND");

        // 비회원 상세 조회
        JsonNode detail = data(send("GET", path, null, null));
        assertThat(detail.path("postId").asString()).isEqualTo(Long.toString(postId));
        assertThat(detail.path("regionName").asString()).isEqualTo("서울특별시 종로구");
        assertThat(detail.path("editable").asBoolean()).isFalse();
        assertThat(detail.path("images").size()).isZero();

        // 사진을 순서대로 붙입니다.
        JsonNode updated = data(send("PUT", path, owner, body("고친 글", "서울 종로구 사직로 1", second, first)));
        assertThat(updated.path("title").asString()).isEqualTo("고친 글");
        assertThat(updated.path("editable").asBoolean()).isTrue();
        assertThat(updated.path("place").path("sourceType").asString()).isEqualTo("TMAP");
        assertThat(imageIds(updated)).containsExactly(Long.toString(second), Long.toString(first));

        // 공개 글에 붙은 사진은 다른 회원과 비회원도 받을 수 있습니다.
        assertThat(send("GET", firstPhoto, other, null).statusCode()).isEqualTo(200);
        assertThat(send("GET", firstPhoto, null, null).statusCode()).isEqualTo(200);

        // 순서를 바꾸고 하나를 새 사진으로 바꾸면, 빠진 사진은 파일까지 지워집니다.
        updated = data(send("PUT", path, owner, body("고친 글", "서울 종로구 사직로 1", first, third)));
        assertThat(imageIds(updated)).containsExactly(Long.toString(first), Long.toString(third));
        await().untilAsserted(() -> assertThat(count("SELECT COUNT(*) FROM files WHERE file_id = " + second)).isZero());

        // 권한·검증
        assertError(send("PUT", path, null, body("비회원", "서울 종로구 사직로 1")), 401, "UNAUTHORIZED");
        assertError(send("PUT", path, other, body("남", "서울 종로구 사직로 1")), 403, "FORBIDDEN");
        assertError(send("DELETE", path, other, null), 403, "FORBIDDEN");
        assertError(send("PUT", path, owner, body("다른 지역", "부산 영도구 전망로 24", first)), 400,
                "PLACE_REGION_MISMATCH");
        long otherPost = insertPost(ownerId, "PLACE", null);
        assertError(send("PUT", "/api/v1/local-posts/" + otherPost, owner, body("사진 재사용", "서울 종로구 사직로 1", first)),
                400, "INVALID_REQUEST");
        assertThat(imageIds(data(send("GET", path, null, null)))).hasSize(2);

        // 숨김 글과 그 사진은 작성자에게만 보입니다.
        jdbc.sql("UPDATE local_posts SET is_hidden = 1 WHERE post_id = :id").param("id", postId).update();
        assertError(send("GET", path, null, null), 404, "NOT_FOUND");
        assertError(send("GET", path, other, null), 404, "NOT_FOUND");
        assertThat(data(send("GET", path, owner, null)).path("hidden").asBoolean()).isTrue();
        assertError(send("GET", firstPhoto, null, null), 404, "FILE_NOT_FOUND");
        assertError(send("GET", firstPhoto, other, null), 404, "FILE_NOT_FOUND");
        assertThat(send("GET", firstPhoto, owner, null).statusCode()).isEqualTo(200);

        // 삭제하면 사진 파일도 정리됩니다.
        assertThat(send("DELETE", path, owner, null).statusCode()).isEqualTo(200);
        assertError(send("GET", path, owner, null), 404, "NOT_FOUND");
        await().untilAsserted(() -> assertThat(count("SELECT COUNT(*) FROM files WHERE uploader_id = " + ownerId)).isZero());
        assertThat(count("SELECT COUNT(*) FROM local_post_images WHERE post_id = " + postId)).isZero();
    }

    @Test
    void coursePostShowsAndChangesOwnCourse() throws Exception {
        long ownerId = newUser();
        long otherId = newUser();
        String owner = token(ownerId);
        long firstCourse = insertCourse(ownerId, "첫 코스");
        long secondCourse = insertCourse(ownerId, "둘째 코스");
        long foreignCourse = insertCourse(otherId, "남의 코스");
        String path = "/api/v1/local-posts/" + insertPost(ownerId, "COURSE", firstCourse);

        JsonNode detail = data(send("GET", path, null, null));
        assertThat(detail.path("place").isNull()).isTrue();
        assertThat(detail.path("course").path("title").asString()).isEqualTo("첫 코스");
        assertThat(detail.path("course").path("departureTime").isNull()).isTrue();

        String body = "{\"title\":\"코스 글\",\"content\":\"본문\",\"courseId\":\"%d\"}";
        JsonNode updated = data(send("PUT", path, owner, body.formatted(secondCourse)));
        assertThat(updated.path("course").path("title").asString()).isEqualTo("둘째 코스");
        assertError(send("PUT", path, owner, body.formatted(foreignCourse)), 404, "NOT_FOUND");

        // 연결이 끊긴 코스는 다시 비공개입니다.
        assertError(send("GET", "/api/v1/courses/" + firstCourse, null, null), 404, "NOT_FOUND");
        assertThat(send("GET", "/api/v1/courses/" + secondCourse, null, null).statusCode()).isEqualTo(200);
    }

    @Test
    void withdrawalRemovesPhotosAndKeepsSentChatAttachments() throws Exception {
        long ownerId = newUser();
        String owner = token(ownerId);
        long postId = insertPost(ownerId, "PLACE", null);
        long attached = upload(ownerId);
        long unattached = upload(ownerId);
        long unsentChat = upload(ownerId, FileDomainType.CHAT);
        long sentChat = upload(ownerId, FileDomainType.CHAT);
        long partnerId = newUser();
        long others = upload(partnerId);
        String partner = token(partnerId);
        String roomId = data(send("POST", "/api/v1/chat/rooms/direct", partner,
                "{\"targetUserId\":\"%d\",\"recruitId\":\"%d\"}".formatted(ownerId,
                        ChatFixtures.insertRecruit(jdbc, ownerId, "사진 문의 모집")))).path("roomId").asString();
        roomIds.add(Long.parseLong(roomId));
        jdbc.sql("INSERT INTO chat_messages (room_id, sender_id, message_type, file_id) VALUES (:room, :sender, 'IMAGE', :file)")
                .param("room", roomId).param("sender", ownerId).param("file", sentChat).update();
        Path unsentChatPath = storedPath(unsentChat);
        data(send("PUT", "/api/v1/local-posts/" + postId, owner, body("사진 글", "서울 종로구 사직로 1", attached)));
        Path attachedPath = storedPath(attached);
        Path unattachedPath = storedPath(unattached);
        assertThat(attachedPath).exists();
        assertThat(unattachedPath).exists();

        assertThat(send("DELETE", "/api/v1/users/me", owner, null).statusCode()).isEqualTo(200);

        // 글에 붙인 사진과 붙이지 않은 업로드 모두 행과 디스크 파일이 지워집니다.
        assertThat(count("SELECT COUNT(*) FROM users WHERE user_id = " + ownerId)).isZero();
        assertThat(count("SELECT COUNT(*) FROM local_posts WHERE post_id = " + postId)).isZero();
        await().untilAsserted(() -> assertThat(count("SELECT COUNT(*) FROM files WHERE file_id IN (" + attached + "," + unattached + ")")).isZero());
        assertThat(attachedPath).doesNotExist();
        assertThat(unattachedPath).doesNotExist();

        // 보내지 않은 채팅 첨부는 지우고, 1:1 방은 메시지·첨부를 남긴 채 읽기 전용이 됩니다. 남의 파일은 그대로입니다.
        await().untilAsserted(() -> assertThat(count("SELECT COUNT(*) FROM files WHERE file_id = " + unsentChat)).isZero());
        assertThat(unsentChatPath).doesNotExist();
        JsonNode room = data(send("GET", "/api/v1/chat/rooms", partner, null)).path(0);
        assertThat(room.path("roomId").asString()).isEqualTo(roomId);
        assertThat(room.path("readOnly").asBoolean()).isTrue();
        assertThat(count("SELECT COUNT(*) FROM chat_messages WHERE sender_id IS NULL AND message_type = 'IMAGE'"
                + " AND room_id = " + roomId)).isEqualTo(1);
        assertThat(storedPath(sentChat)).exists();
        assertThat(storedPath(others)).exists();
        assertThat(count("SELECT COUNT(*) FROM files WHERE pending_delete_at IS NULL AND file_id IN (" + sentChat + ","
                + others + ")")).isEqualTo(2);
    }

    @Test
    void commentsAndRepliesLifecycle() throws Exception {
        long ownerId = newUser();
        long writerId = newUser();
        String owner = token(ownerId);
        String writer = token(writerId);
        long postId = insertPost(ownerId, "PLACE", null);
        long otherPostId = insertPost(ownerId, "PLACE", null);
        String path = "/api/v1/local-posts/" + postId + "/comments";

        String first = comment(path, writer, "첫 댓글", null);
        String second = comment(path, owner, "둘째 댓글", null);
        String reply = comment(path, owner, "고마워요", first);
        String ownReply = comment(path, writer, "내 답글", second);

        JsonNode list = data(send("GET", path, writer, null));
        assertThat(list.size()).isEqualTo(2);
        assertThat(list.path(0).path("commentId").asString()).isEqualTo(first);
        assertThat(list.path(0).path("content").asString()).isEqualTo("첫 댓글");
        assertThat(list.path(0).path("nickname").asString()).startsWith("추천회원");
        // DB 서버가 UTC여도 작성 시각은 한국 시간입니다.
        assertThat(LocalDateTime.parse(list.path(0).path("createdAt").asString()))
                .isCloseTo(LocalDateTime.now(ZoneId.of("Asia/Seoul")), within(1, ChronoUnit.MINUTES));
        assertThat(list.path(0).path("deletable").asBoolean()).isTrue();
        assertThat(list.path(0).path("parentCommentId").isNull()).isTrue();
        assertThat(list.path(0).path("replies").path(0).path("commentId").asString()).isEqualTo(reply);
        assertThat(list.path(0).path("replies").path(0).path("parentCommentId").asString()).isEqualTo(first);
        assertThat(list.path(0).path("replies").path(0).path("deletable").asBoolean()).isFalse();

        // 목록의 댓글 수에는 대댓글도 들어갑니다.
        assertThat(commentCountInList(postId)).isEqualTo(4);
        assertThat(commentCountInList(otherPostId)).isZero();

        // 비회원도 볼 수 있지만 쓰거나 지울 수는 없습니다.
        JsonNode anonymous = data(send("GET", path, null, null));
        assertThat(anonymous.size()).isEqualTo(2);
        assertThat(anonymous.path(0).path("deletable").asBoolean()).isFalse();
        assertThat(anonymous.path(0).path("replies").size()).isEqualTo(1);

        // 권한·검증
        assertError(send("POST", path, null, commentBody("비회원", null)), 401, "UNAUTHORIZED");
        assertError(send("POST", path, writer, commentBody(" ", null)), 400, "INVALID_REQUEST");
        assertError(send("POST", path, writer, commentBody("대대댓글", reply)), 400, "INVALID_REQUEST");
        assertError(send("POST", "/api/v1/local-posts/" + otherPostId + "/comments", writer,
                commentBody("다른 글의 댓글에 답글", first)), 404, "NOT_FOUND");
        assertError(send("DELETE", "/api/v1/comments/" + first, owner, null), 403, "FORBIDDEN");
        assertError(send("DELETE", "/api/v1/comments/" + first, null, null), 401, "UNAUTHORIZED");

        // 숨김 댓글은 작성자에게만 보입니다.
        jdbc.sql("UPDATE comments SET is_hidden = 1 WHERE comment_id = :id").param("id", second).update();
        assertThat(data(send("GET", path, writer, null)).size()).isEqualTo(1);
        assertThat(data(send("GET", path, owner, null)).path(1).path("hidden").asBoolean()).isTrue();

        // 숨김 댓글과 그 대댓글은 목록의 댓글 수에서 빠집니다.
        assertThat(commentCountInList(postId)).isEqualTo(2);

        // 댓글을 지우면 남이 쓴 대댓글도 함께 지워집니다.
        assertThat(send("DELETE", "/api/v1/comments/" + first, writer, null).statusCode()).isEqualTo(200);
        assertThat(count("SELECT COUNT(*) FROM comments WHERE comment_id IN (" + first + "," + reply + ")")).isZero();
        assertError(send("DELETE", "/api/v1/comments/" + first, writer, null), 404, "NOT_FOUND");
        assertThat(count("SELECT COUNT(*) FROM comments WHERE comment_id = " + ownReply)).isEqualTo(1);

        // 글을 지우면 댓글과 좋아요도 남지 않습니다.
        data(send("POST", "/api/v1/local-posts/" + postId + "/likes", writer, null));
        assertThat(send("DELETE", "/api/v1/local-posts/" + postId, owner, null).statusCode()).isEqualTo(200);
        assertThat(count("SELECT COUNT(*) FROM comments WHERE post_id = " + postId)).isZero();
        assertThat(count("SELECT COUNT(*) FROM likes WHERE post_id = " + postId)).isZero();
    }

    @Test
    void likeToggleKeepsCountAndWithdrawalGivesItBack() throws Exception {
        long ownerId = newUser();
        long postId = insertPost(ownerId, "PLACE", null);
        jdbc.sql("UPDATE local_posts SET updated_at = '2026-01-01 00:00:00' WHERE post_id = :id")
                .param("id", postId).update();
        String post = "/api/v1/local-posts/" + postId;
        String likes = post + "/likes";
        long userId = newUser();
        String user = token(userId);

        JsonNode liked = data(send("POST", likes, user, null));
        assertThat(liked.path("liked").asBoolean()).isTrue();
        assertThat(liked.path("likeCount").asInt()).isEqualTo(1);
        JsonNode detail = data(send("GET", post, user, null));
        assertThat(detail.path("liked").asBoolean()).isTrue();
        assertThat(detail.path("likeCount").asInt()).isEqualTo(1);
        assertThat(detail.path("updatedAt").asString()).startsWith("2026-01-01T00:00");
        assertThat(data(send("GET", post, null, null)).path("liked").asBoolean()).isFalse();
        liked = data(send("POST", likes, user, null));
        assertThat(liked.path("liked").asBoolean()).isFalse();
        assertThat(liked.path("likeCount").asInt()).isZero();
        assertError(send("POST", likes, null, null), 401, "UNAUTHORIZED");

        // 여러 회원이 두 글에 동시에 눌러도 실패하거나 수가 어긋나지 않습니다.
        long otherPostId = insertPost(ownerId, "PLACE", null);
        List<String> tokens = new ArrayList<>(List.of(user));
        for (int i = 0; i < 7; i++) {
            tokens.add(token(newUser()));
        }
        List<CompletableFuture<HttpResponse<String>>> calls = new ArrayList<>();
        for (String token : tokens) {
            calls.add(http.sendAsync(request("POST", likes, token, null), HttpResponse.BodyHandlers.ofString()));
            calls.add(http.sendAsync(request("POST", "/api/v1/local-posts/" + otherPostId + "/likes", token, null),
                    HttpResponse.BodyHandlers.ofString()));
        }
        for (var call : calls) {
            assertThat(data(call.join()).path("liked").asBoolean()).isTrue();
        }
        assertLikeCount(postId, 8);
        assertLikeCount(otherPostId, 8);

        // 탈퇴하면 남는 글의 좋아요 수가 줄고, 회원의 댓글도 지워집니다.
        comment(post + "/comments", user, "탈퇴할 회원의 댓글", null);
        assertThat(send("DELETE", "/api/v1/users/me", user, null).statusCode()).isEqualTo(200);
        assertLikeCount(postId, 7);
        assertLikeCount(otherPostId, 7);
        assertThat(count("SELECT COUNT(*) FROM comments WHERE post_id = " + postId)).isZero();
    }

    /** 탈퇴가 시작된 뒤, 회원 행을 잠그기 전에 누른 좋아요도 빠뜨리지 않고 돌려줍니다. */
    @Test
    void likeCommittedDuringWithdrawalIsAlsoGivenBack() throws Exception {
        long postId = insertPost(newUser(), "PLACE", null);
        long userId = newUser();
        String user = token(userId);
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            // 탈퇴 트랜잭션의 첫 조회입니다. REPEATABLE READ에서는 이때의 스냅숏을 끝까지 봅니다.
            assertThat(count("SELECT COUNT(*) FROM likes WHERE user_id = " + userId)).isZero();
            assertThat(http.sendAsync(request("POST", "/api/v1/local-posts/" + postId + "/likes", user, null),
                    HttpResponse.BodyHandlers.ofString()).join().statusCode()).isEqualTo(200);
            jdbc.sql("SELECT user_id FROM users WHERE user_id = :id FOR UPDATE").param("id", userId)
                    .query(Long.class).single();
            likeService.cancelAll(userId);
        });
        assertLikeCount(postId, 0);
    }

    /** 사진 있는 글을 동시에 올리거나 고쳐도 교착으로 실패하지 않습니다. */
    @Test
    void postsWithPhotosAreSavedConcurrently() throws Exception {
        long ownerId = newUser();
        String owner = token(ownerId);
        verifyRegion(ownerId, "11110", LocalDateTime.now().plusDays(1));
        for (int round = 0; round < 8; round++) {
            List<String> created = new ArrayList<>();
            for (var response : sendAll(IntStream.range(0, 4).mapToObj(i -> request("POST", "/api/v1/local-posts", owner,
                    withRegion(body("동시 등록", "서울 종로구 사직로 1", upload(ownerId))))).toList())) {
                created.add(data(response).path("postId").asString());
            }
            for (var response : sendAll(created.stream().map(id -> request("PUT", "/api/v1/local-posts/" + id, owner,
                    body("동시 수정", "서울 종로구 사직로 1", upload(ownerId), upload(ownerId)))).toList())) {
                data(response);
            }
        }
    }

    @Test
    void samePhotoCannotBeAttachedTwiceEvenConcurrently() throws Exception {
        long ownerId = newUser();
        String owner = token(ownerId);
        verifyRegion(ownerId, "11110", LocalDateTime.now().plusDays(1));
        for (int round = 0; round < 8; round++) {
            String post = withRegion(body("같은 사진", "서울 종로구 사직로 1", upload(ownerId)));
            var responses = sendAll(IntStream.range(0, 2)
                    .mapToObj(i -> request("POST", "/api/v1/local-posts", owner, post)).toList());
            assertThat(responses).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(200, 400);
        }
    }

    private List<HttpResponse<String>> sendAll(List<HttpRequest> requests) {
        return requests.stream().map(request -> http.sendAsync(request, HttpResponse.BodyHandlers.ofString())).toList()
                .stream().map(CompletableFuture::join).toList();
    }

    private int commentCountInList(long postId) throws Exception {
        JsonNode list = data(send("GET", "/api/v1/contents?source=LOCAL&sigunguCode=11110&sidoCode=11", null, null));
        for (JsonNode item : list.path("content")) {
            if (item.path("id").asString().equals(Long.toString(postId))) {
                return item.path("commentCount").asInt(-1);
            }
        }
        throw new AssertionError("목록에 글이 없습니다: " + postId);
    }

    private void assertLikeCount(long postId, int expected) {
        assertThat(count("SELECT like_count FROM local_posts WHERE post_id = " + postId)).isEqualTo(expected);
        assertThat(count("SELECT COUNT(*) FROM likes WHERE post_id = " + postId)).isEqualTo(expected);
    }

    private String comment(String path, String token, String content, String parentId) throws Exception {
        return data(send("POST", path, token, commentBody(content, parentId))).path("commentId").asString();
    }

    private static String commentBody(String content, String parentId) {
        return "{\"content\":\"%s\",\"parentCommentId\":%s}".formatted(content,
                parentId == null ? "null" : "\"" + parentId + "\"");
    }

    private long insertPost(long userId, String postType, Long courseId) {
        jdbc.sql("""
                INSERT INTO local_posts (user_id, region_code, post_type, content_type_id, course_id, title, content)
                VALUES (:userId, '11110', :postType, :contentTypeId, :courseId, '[테스트] 추천 글', '본문')
                """).param("userId", userId).param("postType", postType)
                .param("contentTypeId", "COURSE".equals(postType) ? 25 : 39).param("courseId", courseId).update();
        return count("SELECT MAX(post_id) FROM local_posts WHERE user_id = " + userId);
    }

    /** 회원의 인증 지역을 바꿉니다. 회원당 한 지역이라 다시 부르면 덮어씁니다. */
    private void verifyRegion(long userId, String regionCode, LocalDateTime expiresAt) {
        jdbc.sql("""
                REPLACE INTO local_verifications (user_id, region_code, verified_at, expires_at)
                VALUES (:userId, :regionCode, :verifiedAt, :expiresAt)
                """).param("userId", userId).param("regionCode", regionCode)
                .param("verifiedAt", expiresAt.minusDays(90)).param("expiresAt", expiresAt).update();
    }

    private long insertCourse(long userId, String title) {
        jdbc.sql("""
                INSERT INTO travel_courses (user_id, title, departure_name, departure_lat, departure_lng,
                                            arrival_name, arrival_lat, arrival_lng, departure_time)
                VALUES (:userId, :title, '출발', 37.57, 126.97, '도착', 37.58, 126.98, '2026-12-24 09:00:00')
                """).param("userId", userId).param("title", title).update();
        return count("SELECT MAX(course_id) FROM travel_courses WHERE user_id = " + userId);
    }

    private Path storedPath(long fileId) {
        return UPLOAD_DIR.resolve(jdbc.sql("SELECT storage_path FROM files WHERE file_id = :id").param("id", fileId)
                .query(String.class).single());
    }

    private long upload(long userId) {
        return upload(userId, FileDomainType.LOCAL_POST);
    }

    private long upload(long userId, FileDomainType domainType) {
        var file = new MockMultipartFile("file", "photo.png", "image/png", ImageSamples.plain("png"));
        long id = Long.parseLong(fileService.upload(userId, domainType, file).getFileId());
        fileIds.add(id);
        return id;
    }

    private static String body(String title, String address, long... images) {
        return """
                {"postType":"PLACE","title":"%s","content":"본문","contentTypeId":39,
                 "place":{"sourceType":"TMAP","externalPlaceId":"poi-1","placeName":"작은 식탁","address":"%s",
                          "lat":37.573,"lng":126.979},
                 "fileIds":%s}
                """.formatted(title, address, java.util.Arrays.toString(images));
    }

    private static String withRegion(String body) {
        return body.replaceFirst("\\{", "{\"regionCode\":\"11110\",");
    }

    private static List<String> imageIds(JsonNode post) {
        List<String> ids = new ArrayList<>();
        post.path("images").forEach(image -> ids.add(image.path("fileId").asString()));
        return ids;
    }

    private long newUser() {
        LocalDateTime now = LocalDateTime.now();
        long id = users.signUp("google", UUID.randomUUID().toString(), "추천회원", now, now).getUserId();
        userIds.add(id);
        return id;
    }

    private String token(long userId) {
        return sessions.open(userId).getAccessToken();
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    private HttpResponse<String> send(String method, String path, String token, String body) throws Exception {
        return http.send(request(method, path, token, body), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest request(String method, String path, String token, String body) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).method(method,
                body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return request.build();
    }

    private JsonNode data(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return json.readTree(response.body()).path("data");
    }

    private void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        JsonNode body = json.readTree(response.body());
        assertThat(body.path("success").asBoolean()).isFalse();
        assertThat(body.path("code").asString()).isEqualTo(code);
    }

    private static Path createUploadDir() {
        try {
            return Files.createTempDirectory("masil-local-post-api-test");
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
