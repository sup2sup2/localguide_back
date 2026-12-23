package com.masil.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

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
import org.springframework.transaction.support.TransactionTemplate;

import com.masil.auth.service.AuthService;
import com.masil.file.ImageSamples;
import com.masil.file.domain.FileDomainType;
import com.masil.file.service.FileService;
import com.masil.user.service.UserService;
import com.zaxxer.hikari.HikariDataSource;

/**
 * 연결 풀(10개)보다 많은 회원이 동시에 탈퇴하는 상황을 실제 서버·MySQL로 돌려 봅니다.
 * 한 요청이 연결을 두 개 쓰면 서로 두 번째 연결을 기다리다 모두 실패합니다. 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=",
        "spring.datasource.hikari.connection-timeout=5000"})
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
class WithdrawalConcurrencyTest {
    private static final Path UPLOAD_DIR = createUploadDir();
    private static final int MEMBERS = 30;

    @LocalServerPort
    int port;

    @Autowired
    UserService users;

    @Autowired
    AuthService sessions;

    @Autowired
    FileService files;

    @Autowired
    HikariDataSource pool;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transactions;

    private final HttpClient http = HttpClient.newHttpClient();
    private final List<Long> userIds = new ArrayList<>();
    private final List<Long> fileIds = new ArrayList<>();

    @DynamicPropertySource
    static void uploadDir(DynamicPropertyRegistry registry) {
        registry.add("masil.file.upload-dir", UPLOAD_DIR::toString);
    }

    @AfterEach
    void cleanUp() {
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

    /** 좋아요와 사진이 있는 회원들입니다. 사진은 커밋된 뒤에 지우므로 이때도 연결을 더 쓰면 안 됩니다. */
    @Test
    void moreMembersThanConnectionsWithdrawAtOnce() {
        assertThat(pool.getMaximumPoolSize()).isLessThan(MEMBERS);
        for (int round = 0; round < 3; round++) {
            long author = newUser();
            List<Long> posts = List.of(newPost(author), newPost(author), newPost(author));
            List<Long> members = new ArrayList<>();
            for (int i = 0; i < MEMBERS; i++) {
                long member = newUser();
                members.add(member);
                posts.forEach(post -> like(member, post));
                upload(member, FileDomainType.LOCAL_POST);
                upload(member, FileDomainType.CHAT);
            }

            long started = System.nanoTime();
            List<Integer> statuses = withdrawAll(members);
            Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

            assertThat(statuses).hasSize(MEMBERS).containsOnly(200);
            assertThat(elapsed).isLessThan(Duration.ofSeconds(5));
            posts.forEach(post -> assertThat(count("SELECT like_count FROM local_posts WHERE post_id = " + post))
                    .isZero());
            assertThat(count("SELECT COUNT(*) FROM users WHERE user_id IN (" + join(members) + ")")).isZero();
        }
        await().untilAsserted(() -> assertThat(count("SELECT COUNT(*) FROM files WHERE file_id IN (" + join(fileIds)
                + ")")).isZero());
    }

    /** 한 회원의 요청이 겹치면 하나만 탈퇴를 처리하고, 나머지는 이미 없는 회원으로 답합니다. */
    @Test
    void repeatedWithdrawalsOfOneMemberSucceedOnce() {
        long author = newUser();
        long post = newPost(author);
        for (int round = 0; round < 5; round++) {
            long member = newUser();
            like(member, post);
            newPost(member);

            List<Integer> statuses = withdrawAll(Collections.nCopies(15, member));

            assertThat(statuses).containsOnly(200, 401).containsOnlyOnce(200);
            assertThat(count("SELECT like_count FROM local_posts WHERE post_id = " + post)).isZero();
        }
    }

    /** 서로의 글에 좋아요를 누른 두 회원이 동시에 탈퇴해도 교착으로 실패하지 않습니다. */
    @Test
    void membersWhoLikedEachOtherWithdrawTogether() {
        for (int round = 0; round < 20; round++) {
            long first = newUser();
            long second = newUser();
            long postOfFirst = newPost(first);
            long postOfSecond = newPost(second);
            like(first, postOfSecond);
            like(second, postOfFirst);

            assertThat(withdrawAll(List.of(first, second))).containsOnly(200);
        }
    }

    /** 남의 글에 단 댓글을 지우는 요청과 그 회원의 탈퇴가 겹쳐도 교착으로 실패하지 않습니다. */
    @Test
    void deletingACommentWhileItsAuthorWithdraws() {
        long author = newUser();
        long other = newUser();
        List<Long> posts = List.of(newPost(author), newPost(author));
        for (int round = 0; round < 200; round++) {
            long member = newUser();
            String token = sessions.open(member).getAccessToken();
            List<Long> comments = new ArrayList<>();
            for (long post : posts) {
                comments.add(newComment(member, post, null));
                newComment(other, post, comments.getLast());
                newComment(member, post, null);
            }
            List<String> paths = new ArrayList<>(List.of("/api/v1/users/me"));
            comments.reversed().forEach(comment -> paths.add("/api/v1/comments/" + comment));
            if (round % 2 == 0) {
                Collections.reverse(paths);
            }
            List<Integer> statuses = paths.stream().map(path -> http.sendAsync(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).DELETE()
                            .header("Authorization", "Bearer " + token).build(),
                    HttpResponse.BodyHandlers.ofString())).toList().stream()
                    .map(CompletableFuture::join).map(HttpResponse::statusCode).toList();

            // 탈퇴가 먼저 끝나면 댓글이 없거나(404) 회원이 없습니다(401).
            assertThat(statuses).as("round " + round).isSubsetOf(200, 401, 404);
            assertThat(count("SELECT COUNT(*) FROM users WHERE user_id = " + member)).isZero();
        }
        assertThat(count("SELECT COUNT(*) FROM comments WHERE post_id IN (" + join(posts) + ")")).isZero();
    }

    /** 탈퇴는 댓글만 단 글도 먼저 잠급니다. 그 글의 댓글을 지우던 요청이 끝난 뒤에 댓글을 지웁니다. */
    @Test
    void withdrawalWaitsForThePostOfItsComment() throws Exception {
        long post = newPost(newUser());
        long member = newUser();
        long comment = newComment(member, post, null);
        CompletableFuture<Void> withdrawal = transactions.execute(status -> {
            jdbc.sql("SELECT post_id FROM local_posts WHERE post_id = :id FOR UPDATE").param("id", post)
                    .query(Long.class).single();
            var running = CompletableFuture.runAsync(() -> users.withdraw(member));
            try {
                Thread.sleep(500);
            } catch (InterruptedException ex) {
                throw new IllegalStateException(ex);
            }
            assertThat(running).isNotDone();
            assertThat(jdbc.sql("DELETE FROM comments WHERE comment_id = :id").param("id", comment).update()).isOne();
            return running;
        });
        withdrawal.get(10, TimeUnit.SECONDS);
        assertThat(count("SELECT COUNT(*) FROM users WHERE user_id = " + member)).isZero();
    }

    private long newComment(long userId, long postId, Long parentId) {
        return transactions.execute(status -> {
            jdbc.sql("INSERT INTO comments (post_id, user_id, parent_comment_id, content)"
                    + " VALUES (:post, :user, :parent, '댓글')").param("post", postId).param("user", userId)
                    .param("parent", parentId).update();
            return count("SELECT LAST_INSERT_ID()");
        });
    }

    private List<Integer> withdrawAll(List<Long> members) {
        List<String> tokens = members.stream().map(member -> sessions.open(member).getAccessToken()).toList();
        return tokens.stream().map(token -> http.sendAsync(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/users/me")).DELETE()
                        .header("Authorization", "Bearer " + token).build(),
                HttpResponse.BodyHandlers.ofString())).toList().stream()
                .map(CompletableFuture::join).map(HttpResponse::statusCode).toList();
    }

    private void upload(long userId, FileDomainType type) {
        fileIds.add(Long.parseLong(files.upload(userId, type,
                new MockMultipartFile("file", "a.png", null, ImageSamples.plain("png"))).getFileId()));
    }

    private long newUser() {
        LocalDateTime now = LocalDateTime.now();
        long id = users.signUp("google", UUID.randomUUID().toString(), "동시탈퇴", now, now).getUserId();
        userIds.add(id);
        return id;
    }

    private long newPost(long userId) {
        jdbc.sql("""
                INSERT INTO local_posts (user_id, region_code, post_type, content_type_id, title, content)
                VALUES (:userId, '11110', 'PLACE', 39, '[테스트] 동시 탈퇴', '본문')
                """).param("userId", userId).update();
        return count("SELECT MAX(post_id) FROM local_posts WHERE user_id = " + userId);
    }

    private void like(long userId, long postId) {
        jdbc.sql("INSERT INTO likes (post_id, user_id) VALUES (:post, :user)").param("post", postId)
                .param("user", userId).update();
        jdbc.sql("UPDATE local_posts SET like_count = like_count + 1 WHERE post_id = :post").param("post", postId)
                .update();
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    private static String join(List<Long> ids) {
        return String.join(",", ids.stream().map(String::valueOf).toList());
    }

    private static Path createUploadDir() {
        try {
            return Files.createTempDirectory("masil-withdrawal-test");
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
