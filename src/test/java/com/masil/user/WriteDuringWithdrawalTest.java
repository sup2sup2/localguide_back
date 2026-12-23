package com.masil.user;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import com.masil.auth.service.AuthService;
import com.masil.file.ImageSamples;
import com.masil.user.service.UserService;

/**
 * 쓰기 요청을 처리하는 사이 그 회원이 탈퇴하는 상황을 실제 서버·MySQL로 돌려 봅니다.
 * 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties =
        "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=")
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
// 캐시에 남은 컨텍스트마다 DB 연결을 10개씩 쥐어 전체 테스트가 MySQL의 연결 한도를 넘으므로 끝나면 닫습니다.
@DirtiesContext
class WriteDuringWithdrawalTest {
    private static final Path UPLOAD_DIR = createUploadDir();

    @LocalServerPort
    int port;

    @Autowired
    UserService users;

    @Autowired
    AuthService sessions;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transactions;

    private final HttpClient http = HttpClient.newHttpClient();
    private final List<Long> userIds = new ArrayList<>();

    @DynamicPropertySource
    static void uploadDir(DynamicPropertyRegistry registry) {
        registry.add("masil.file.upload-dir", UPLOAD_DIR::toString);
    }

    @AfterEach
    void cleanUp() {
        userIds.forEach(id -> {
            jdbc.sql("DELETE FROM chat_rooms WHERE user_low_id = :id OR user_high_id = :id").param("id", id).update();
            jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", id).update();
        });
    }

    @AfterAll
    static void removeUploadDir() throws IOException {
        try (var paths = Files.walk(UPLOAD_DIR)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    /** 탈퇴가 끝나기를 기다리던 쓰기는 401입니다. 올리던 파일은 디스크에 남지 않습니다. */
    @Test
    void writesWaitingForTheWithdrawalAreUnauthorized() throws Exception {
        long author = newUser();
        long post = newPost(author);
        long recruit = newRecruit(author);
        for (String kind : List.of("likes", "comments", "room", "files", "courses")) {
            long member = newUser();
            HttpRequest request = request(kind, sessions.open(member).getAccessToken(), post, author, recruit);
            CompletableFuture<HttpResponse<String>> call = transactions.execute(status -> {
                jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", member).update();
                var sent = http.sendAsync(request, HttpResponse.BodyHandlers.ofString());
                sleep(500);
                assertThat(sent).as(kind).isNotDone();
                return sent;
            });
            HttpResponse<String> response = call.get(10, TimeUnit.SECONDS);
            assertThat(response.statusCode()).as(kind + response.body()).isEqualTo(401);
            assertThat(response.body()).contains("\"UNAUTHORIZED\"");
        }
        try (var paths = Files.walk(UPLOAD_DIR)) {
            assertThat(paths.filter(Files::isRegularFile)).isEmpty();
        }
        assertThat(count("SELECT like_count FROM local_posts WHERE post_id = " + post)).isZero();
    }

    /** 겹치는 때를 바꿔 가며 보내도 교착이나 외래키 오류가 500으로 나가지 않습니다. */
    @Test
    void everyWriteAtTheMomentOfWithdrawalHasAnAnswer() throws Exception {
        long author = newUser();
        long recruit = newRecruit(author);
        Set<Integer> statuses = new HashSet<>();
        for (int round = 0; round < 80; round++) {
            long member = newUser();
            long post = newPost(author);
            String token = sessions.open(member).getAccessToken();
            List<CompletableFuture<HttpResponse<String>>> calls = new ArrayList<>();
            for (String kind : List.of("likes", "comments", "room", "files", "comments", "files", "likes")) {
                calls.add(http.sendAsync(request(kind, token, post, author, recruit),
                        HttpResponse.BodyHandlers.ofString()));
            }
            sleep(round % 16);
            users.withdraw(member);
            for (var call : calls) {
                HttpResponse<String> response = call.get(20, TimeUnit.SECONDS);
                // 방을 여는 사이 탈퇴가 그 방을 정리하면 방이 없습니다(404).
                assertThat(response.statusCode()).as("round " + round + " " + response.uri() + response.body())
                        .isIn(200, 401, 404);
                statuses.add(response.statusCode());
            }
            assertThat(count("SELECT like_count FROM local_posts WHERE post_id = " + post)).isZero();
        }
        assertThat(statuses).contains(200, 401);
    }

    private HttpRequest request(String kind, String token, long post, long author, long recruit) {
        var request = HttpRequest.newBuilder().header("Authorization", "Bearer " + token);
        String api = "http://127.0.0.1:" + port + "/api/v1/";
        if (kind.equals("files")) {
            return request.uri(URI.create(api + "files?domainType=LOCAL_POST"))
                    .header("Content-Type", "multipart/form-data; boundary=b")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(photo())).build();
        }
        String path = switch (kind) {
            case "room" -> "chat/rooms/direct";
            case "courses" -> "courses";
            default -> "local-posts/" + post + "/" + kind;
        };
        String body = switch (kind) {
            case "room" -> "{\"targetUserId\":%d,\"recruitId\":%d}".formatted(author, recruit);
            case "courses" -> """
                    {"title":"c","departure":{"name":"a","lat":37,"lng":127},"arrival":{"name":"b","lat":37,"lng":127},
                     "departureTime":"2026-12-20T09:00:00"}""";
            default -> "{\"content\":\"댓글\"}";
        };
        return request.uri(URI.create(api + path)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
    }

    private static byte[] photo() {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes("--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.png\"\r\n\r\n"
                .getBytes(StandardCharsets.UTF_8));
        body.writeBytes(ImageSamples.plain("png"));
        body.writeBytes("\r\n--b--\r\n".getBytes(StandardCharsets.UTF_8));
        return body.toByteArray();
    }

    private long newUser() {
        LocalDateTime now = LocalDateTime.now();
        long id = users.signUp("google", UUID.randomUUID().toString(), "탈퇴쓰기", now, now).getUserId();
        userIds.add(id);
        return id;
    }

    private long newPost(long userId) {
        jdbc.sql("""
                INSERT INTO local_posts (user_id, region_code, post_type, content_type_id, title, content)
                VALUES (:userId, '11110', 'PLACE', 39, '[테스트] 탈퇴와 쓰기', '본문')
                """).param("userId", userId).update();
        return count("SELECT MAX(post_id) FROM local_posts WHERE user_id = " + userId);
    }

    private long newRecruit(long userId) {
        jdbc.sql("""
                INSERT INTO guide_recruits (user_id, region_code, title, description, meeting_at, meeting_place,
                                            max_participants)
                VALUES (:userId, '11110', '[테스트] 탈퇴와 쓰기', '설명', :meetingAt, '역', 3)
                """).param("userId", userId).param("meetingAt", LocalDateTime.now().plusDays(3)).update();
        return count("SELECT MAX(recruit_id) FROM guide_recruits WHERE user_id = " + userId);
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static Path createUploadDir() {
        try {
            return Files.createTempDirectory("masil-write-withdrawal-test");
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
