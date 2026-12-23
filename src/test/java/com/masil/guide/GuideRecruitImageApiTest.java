package com.masil.guide;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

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
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.masil.auth.service.AuthService;
import com.masil.file.ImageSamples;
import com.masil.user.service.UserService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 모집 글 사진의 등록·수정·공개·정리를 실제 서버·MySQL로 돌려 봅니다. 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties =
        "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=")
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
class GuideRecruitImageApiTest {
    private static final String RECRUITS = "/api/v1/guide-recruits";
    private static final LocalDateTime MEETING = LocalDateTime.now().plusDays(3).truncatedTo(ChronoUnit.SECONDS);
    private static final Path UPLOAD_DIR = temporaryDirectory();

    @LocalServerPort
    int port;

    @Autowired
    UserService users;

    @Autowired
    AuthService sessions;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    ObjectMapper json;

    private final HttpClient http = HttpClient.newHttpClient();
    private final List<Long> userIds = new ArrayList<>();
    private final List<String> fileIds = new ArrayList<>();
    private String guide;

    @DynamicPropertySource
    static void uploadDir(DynamicPropertyRegistry registry) {
        registry.add("masil.file.upload-dir", UPLOAD_DIR::toString);
    }

    @BeforeEach
    void setUp() {
        guide = verifiedGuide();
    }

    @AfterEach
    void cleanUp() {
        // 회원을 지우면 files.uploader_id는 SET NULL이므로 파일 행은 따로 지웁니다.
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
    void photosAreShownInOrderToEveryoneWhileTheRecruitIsVisible() throws Exception {
        String a = upload(guide, "GUIDE_RECRUIT");
        String b = upload(guide, "GUIDE_RECRUIT");
        assertThat(download(a, null)).isEqualTo(404);
        assertThat(download(a, guide)).isEqualTo(200);

        String recruit = create(body(b + "," + a));
        String plain = create(body(null));
        assertThat(images(data(send("GET", RECRUITS + "/" + recruit, null, null)))).containsExactly(b, a);
        assertThat(images(data(send("GET", RECRUITS + "/" + plain, null, null)))).isEmpty();
        JsonNode list = data(send("GET", RECRUITS + "?regionCode=11110&size=2", null, null)).path("content");
        assertThat(images(list.path(0))).isEmpty();
        assertThat(images(list.path(1))).containsExactly(b, a);
        assertThat(list.path(1).path("images").path(0).path("url").asString())
                .isEqualTo("/api/v1/files/" + b + "/download");
        assertThat(images(data(send("GET", "/api/v1/users/me/recruits", guide, null)).path(1))).containsExactly(b, a);
        assertThat(download(a, null)).isEqualTo(200);

        jdbc.sql("UPDATE guide_recruits SET is_hidden = 1 WHERE recruit_id = :id").param("id", recruit).update();
        assertThat(download(a, null)).isEqualTo(404);
        assertThat(download(a, guide)).isEqualTo(200);
    }

    @Test
    void editingReordersAndRemovesPhotosAndLeavesThemWhenOmitted() throws Exception {
        String a = upload(guide, "GUIDE_RECRUIT");
        String b = upload(guide, "GUIDE_RECRUIT");
        String path = RECRUITS + "/" + create(body(a + "," + b));

        assertThat(images(data(send("PUT", path, guide, body(null))))).containsExactly(a, b);
        String c = upload(guide, "GUIDE_RECRUIT");
        assertThat(images(data(send("PUT", path, guide, body(c + "," + a))))).containsExactly(c, a);
        assertThat(download(b, guide)).isEqualTo(404);
        await().untilAsserted(() -> assertThat(count("SELECT COUNT(*) FROM files WHERE file_id = " + b)).isZero());

        assertThat(images(data(send("PUT", path, guide, body(""))))).isEmpty();
        await().untilAsserted(() -> assertThat(count("SELECT COUNT(*) FROM files WHERE file_id IN (" + a + "," + c + ")")).isZero());
    }

    @Test
    void onlyMyOwnUnusedTourPhotosAreAccepted() throws Exception {
        String mine = upload(guide, "GUIDE_RECRUIT");
        String others = upload(verifiedGuide(), "GUIDE_RECRUIT");
        String post = upload(guide, "LOCAL_POST");
        assertError(send("POST", RECRUITS, guide, body(others)), 404, "FILE_NOT_FOUND");
        assertError(send("POST", RECRUITS, guide, body(post)), 404, "FILE_NOT_FOUND");
        assertError(send("POST", RECRUITS, guide, body(mine + "," + mine)), 400, "INVALID_REQUEST");
        assertError(send("POST", RECRUITS, guide, body("1,2,3,4,5,6,7,8,9,10,11")), 400, "INVALID_REQUEST");

        String recruit = create(body(mine));
        assertError(send("POST", RECRUITS, guide, body(mine)), 400, "INVALID_REQUEST");
        assertThat(images(data(send("GET", RECRUITS + "/" + recruit, null, null)))).containsExactly(mine);
        assertThat(count("SELECT COUNT(*) FROM guide_recruits WHERE user_id = " + userIds.getFirst())).isEqualTo(1);
    }

    @Test
    void withdrawalRemovesAttachedAndUnusedPhotos() throws Exception {
        String attached = upload(guide, "GUIDE_RECRUIT");
        String unused = upload(guide, "GUIDE_RECRUIT");
        create(body(attached));
        List<Path> stored = storedPaths(attached, unused);
        assertThat(stored).hasSize(2).allSatisfy(path -> assertThat(path).exists());

        data(send("DELETE", "/api/v1/users/me", guide, null));
        await().untilAsserted(() -> assertThat(count("SELECT COUNT(*) FROM files WHERE file_id IN (" + attached + "," + unused + ")")).isZero());
        assertThat(stored).allSatisfy(path -> assertThat(path).doesNotExist());
    }

    @Test
    void deletionByAdminRemovesPhotosWithTheRecruit() throws Exception {
        String a = upload(guide, "GUIDE_RECRUIT");
        String b = upload(guide, "GUIDE_RECRUIT");
        String recruit = create(body(a + "," + b));
        String kept = upload(guide, "GUIDE_RECRUIT");
        create(body(kept));
        List<Path> stored = storedPaths(a, b);
        assertThat(stored).hasSize(2).allSatisfy(path -> assertThat(path).exists());

        data(send("DELETE", "/api/v1/admin/contents/recruit/" + recruit, admin(), null));
        await().untilAsserted(() -> assertThat(count("SELECT COUNT(*) FROM files WHERE file_id IN (" + a + "," + b + ")")).isZero());
        assertThat(stored).allSatisfy(path -> assertThat(path).doesNotExist());
        assertThat(download(kept, null)).isEqualTo(200);
    }

    /** 사진 없는 글을 함께 올려도 서로 잠금을 기다리다 실패하지 않습니다. */
    @Test
    void recruitsCanBeCreatedAtTheSameTime() throws Exception {
        List<String> bodies = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            bodies.add(body(i % 2 == 0 ? upload(guide, "GUIDE_RECRUIT") : ""));
        }
        var calls = bodies.stream().map(body -> http.sendAsync(request("POST", RECRUITS, guide, body),
                HttpResponse.BodyHandlers.ofString())).toList();
        assertThat(calls).allSatisfy(call -> assertThat(call.join().statusCode()).as(call.join().body()).isEqualTo(200));
    }

    // ---- helpers ----

    /** fileIds는 쉼표로 이은 파일 ID입니다. null이면 요청에서 뺍니다. */
    private static String body(String fileIds) {
        return """
                {"regionCode":"11110","title":"사진 투어","description":"함께 걸어요","meetingAt":"%s",
                 "meetingPlace":"경복궁역","maxParticipants":3%s}
                """.formatted(MEETING, fileIds == null ? "" : ",\"fileIds\":[" + fileIds + "]");
    }

    private String create(String body) throws Exception {
        return data(send("POST", RECRUITS, guide, body)).path("recruitId").asString();
    }

    private static List<String> images(JsonNode recruit) {
        assertThat(recruit.path("images").isArray()).isTrue();
        List<String> ids = new ArrayList<>();
        recruit.path("images").forEach(image -> ids.add(image.path("fileId").asString()));
        return ids;
    }

    private int download(String fileId, String token) throws Exception {
        return send("GET", "/api/v1/files/" + fileId + "/download", token, null).statusCode();
    }

    private String upload(String token, String domainType) throws Exception {
        String boundary = "masil-" + UUID.randomUUID();
        var body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"domainType\"\r\n\r\n" + domainType
                + "\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"photo.png\""
                + "\r\nContent-Type: image/png\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(ImageSamples.plain("png"));
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/files"))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build();
        String id = data(http.send(request, HttpResponse.BodyHandlers.ofString())).path("fileId").asString();
        fileIds.add(id);
        return id;
    }

    private List<Path> storedPaths(String... ids) {
        return jdbc.sql("SELECT storage_path FROM files WHERE file_id IN (:ids)").param("ids", List.of(ids))
                .query(String.class).list().stream().map(UPLOAD_DIR::resolve).toList();
    }

    private String admin() {
        LocalDateTime now = LocalDateTime.now();
        long id = users.signUp("google", UUID.randomUUID().toString(), "사진관리자", now, now).getUserId();
        userIds.add(id);
        jdbc.sql("UPDATE users SET role = 'ADMIN' WHERE user_id = :id").param("id", id).update();
        return sessions.open(id).getAccessToken();
    }

    private String verifiedGuide() {
        LocalDateTime now = LocalDateTime.now();
        long id = users.signUp("google", UUID.randomUUID().toString(), "사진가이드", now, now).getUserId();
        userIds.add(id);
        jdbc.sql("""
                INSERT INTO local_verifications (user_id, region_code, verified_at, expires_at)
                VALUES (:id, '11110', :now, :expires)
                """).param("id", id).param("now", now).param("expires", now.plusDays(90)).update();
        return sessions.open(id).getAccessToken();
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
        assertThat(json.readTree(response.body()).path("code").asString()).isEqualTo(code);
    }

    private static Path temporaryDirectory() {
        try {
            return Files.createTempDirectory("masil-tour-photos");
        } catch (IOException ex) {
            throw new java.io.UncheckedIOException(ex);
        }
    }
}
