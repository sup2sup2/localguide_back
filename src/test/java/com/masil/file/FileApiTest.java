package com.masil.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.masil.auth.service.AuthService;
import com.masil.file.dao.FileDao;
import com.masil.file.domain.FileDomainType;
import com.masil.file.domain.StoredFile;
import com.masil.file.service.FileService;
import com.masil.user.service.UserService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 파일 업로드→다운로드→삭제 대기를 실제 서버·MySQL로 돌려 봅니다. 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties =
        "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=")
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
class FileApiTest {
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
    FileDao files;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    ObjectMapper json;

    private final HttpClient http = HttpClient.newHttpClient();
    private final List<Long> userIds = new ArrayList<>();
    private final List<Long> fileIds = new ArrayList<>();

    @DynamicPropertySource
    static void uploadDir(DynamicPropertyRegistry registry) {
        registry.add("masil.file.upload-dir", UPLOAD_DIR::toString);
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
    void uploadDownloadAndPendingDeleteFlow() throws Exception {
        long ownerId = newUser();
        String owner = token(ownerId);
        String other = token(newUser());
        byte[] content = "채팅 첨부 내용".getBytes(StandardCharsets.UTF_8);

        var uploaded = upload(owner, "CHAT", "회의 메모.TXT", content);
        JsonNode data = data(uploaded);
        String fileId = data.path("fileId").asString();
        fileIds.add(Long.parseLong(fileId));
        assertThat(data.path("domainType").asString()).isEqualTo("CHAT");
        assertThat(data.path("originalName").asString()).isEqualTo("회의 메모.TXT");
        assertThat(data.path("contentType").asString()).isEqualTo("text/plain");
        assertThat(data.path("fileSize").asLong()).isEqualTo(content.length);

        String storagePath = jdbc.sql("SELECT storage_path FROM files WHERE file_id = :id").param("id", fileId)
                .query(String.class).single();
        assertThat(storagePath).startsWith("chat/").endsWith(".txt");
        assertThat(UPLOAD_DIR.resolve(storagePath)).hasBinaryContent(content);

        // 본인 다운로드: 스트리밍, attachment, RFC 5987 파일 이름
        String path = "/api/v1/files/" + fileId + "/download";
        var downloaded = http.send(request("GET", path, owner).build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(downloaded.statusCode()).isEqualTo(200);
        assertThat(downloaded.body()).isEqualTo(content);
        assertThat(downloaded.headers().firstValue("content-type").orElseThrow()).startsWith("text/plain");
        assertThat(downloaded.headers().firstValue("content-disposition").orElseThrow())
                .startsWith("attachment").contains("filename*=UTF-8''%ED%9A%8C%EC%9D%98%20%EB%A9%94%EB%AA%A8.TXT");

        // 남·비회원·없는 파일은 모두 404
        assertError(send("GET", path, other), 404, "FILE_NOT_FOUND");
        assertError(send("GET", path, null), 404, "FILE_NOT_FOUND");
        assertError(send("GET", "/api/v1/files/999999999999/download", owner), 404, "FILE_NOT_FOUND");
        assertError(send("GET", "/api/v1/files/abc/download", owner), 400, "INVALID_REQUEST");

        // 삭제 대기 표시 → 커밋 후 디스크·행 정리
        assertThat(fileService.markForDeletion(List.of(Long.parseLong(fileId)))).isEqualTo(1);
        await().untilAsserted(() -> assertThat(jdbc.sql("SELECT COUNT(*) FROM files WHERE file_id = :id")
                .param("id", fileId).query(Long.class).single()).isZero());
        assertThat(UPLOAD_DIR.resolve(storagePath)).doesNotExist();
        assertError(send("GET", path, owner), 404, "FILE_NOT_FOUND");
    }

    @Test
    void pendingDeleteBlocksDownloadAndInvalidUploadsAreRejected() throws Exception {
        long ownerId = newUser();
        String owner = token(ownerId);

        String fileId = data(upload(owner, "LOCAL_POST", "photo.PNG", ImageSamples.plain("png")))
                .path("fileId").asString();
        fileIds.add(Long.parseLong(fileId));
        jdbc.sql("UPDATE files SET pending_delete_at = CURRENT_TIMESTAMP WHERE file_id = :id").param("id", fileId)
                .update();
        assertError(send("GET", "/api/v1/files/" + fileId + "/download", owner), 404, "FILE_NOT_FOUND");

        assertError(upload(owner, "LOCAL_POST", "doc.pdf", new byte[] {1}), 400, "UNSUPPORTED_FILE_TYPE");
        assertError(upload(owner, "CHAT", "run.exe", new byte[] {1}), 400, "UNSUPPORTED_FILE_TYPE");
        assertError(upload(owner, "CHAT", "empty.txt", new byte[0]), 400, "EMPTY_FILE");
        assertError(upload(owner, "PROFILE", "a.png", new byte[] {1}), 400, "INVALID_REQUEST");
        assertError(upload(null, "CHAT", "a.txt", new byte[] {1}), 401, "UNAUTHORIZED");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM files WHERE uploader_id = :id").param("id", ownerId)
                .query(Long.class).single()).isEqualTo(1);
    }

    /** 저장된 사본이 있으면 본문을 다시 보내지 않지만, 권한은 매번 확인합니다. */
    @Test
    void savedCopyIsReusedOnlyWhileTheViewerMaySeeTheFile() throws Exception {
        long ownerId = newUser();
        String owner = token(ownerId);
        String other = token(newUser());
        for (String domainType : List.of("LOCAL_POST", "GUIDE_RECRUIT")) {
            String fileId = data(upload(owner, domainType, "photo.png", ImageSamples.plain("png"))).path("fileId")
                    .asString();
            fileIds.add(Long.parseLong(fileId));
            String path = "/api/v1/files/" + fileId + "/download";

            var first = send("GET", path, owner);
            String etag = first.headers().firstValue("etag").orElseThrow();
            // ID는 DB를 새로 만들면 다시 쓰이고, 저장 이름은 드러내지 않습니다.
            String storedName = jdbc.sql("SELECT stored_name FROM files WHERE file_id = :id").param("id", fileId)
                    .query(String.class).single();
            assertThat(etag).matches("\"[0-9a-f]{32}\"").doesNotContain(storedName.substring(0, 8));
            assertThat(http.send(request("GET", path, owner).header("If-None-Match", "\"" + fileId + "\"").build(),
                    HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
            assertThat(first.headers().allValues("cache-control")).singleElement().asString().contains("no-cache",
                    "private").doesNotContain("max-age", "public");
            assertThat(first.headers().firstValue("pragma")).isEmpty();

            var again = http.send(request("GET", path, owner).header("If-None-Match", etag).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(again.statusCode()).isEqualTo(304);
            assertThat(again.body()).isEmpty();
            assertThat(again.headers().firstValue("cache-control").orElseThrow()).contains("no-cache", "private");

            // 로그아웃한 뒤의 비회원이나 같은 브라우저의 다른 회원은 남의 사본을 304로 확인받지 못합니다.
            for (String viewer : new String[] {other, null}) {
                var refused = http.send(request("GET", path, viewer).header("If-None-Match", etag).build(),
                        HttpResponse.BodyHandlers.ofString());
                assertError(refused, 404, "FILE_NOT_FOUND");
                assertThat(refused.headers().firstValue("cache-control").orElseThrow()).contains("no-store");
                assertThat(refused.headers().firstValue("etag")).isEmpty();
            }
        }
    }

    /** 채팅 파일은 공용 PC의 디스크에 남지 않게 저장하지 못하게 하고, 매번 본문을 보냅니다. */
    @Test
    void chatFileIsNeverStoredByTheBrowser() throws Exception {
        String owner = token(newUser());
        String fileId = data(upload(owner, "CHAT", "photo.png", ImageSamples.plain("png"))).path("fileId").asString();
        fileIds.add(Long.parseLong(fileId));
        String path = "/api/v1/files/" + fileId + "/download";

        for (var request : List.of(request("GET", path, owner),
                request("GET", path, owner).header("If-None-Match", "\"" + fileId + "\""))) {
            var response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).isNotEmpty();
            assertThat(response.headers().allValues("cache-control")).singleElement().asString().contains("no-store");
            assertThat(response.headers().firstValue("etag")).isEmpty();
        }
    }

    @Test
    void hiddenPhotoIsRefusedEvenWithASavedCopy() throws Exception {
        long ownerId = newUser();
        String fileId = data(upload(token(ownerId), "LOCAL_POST", "photo.png", ImageSamples.plain("png")))
                .path("fileId").asString();
        fileIds.add(Long.parseLong(fileId));
        jdbc.sql("""
                INSERT INTO local_posts (user_id, region_code, post_type, content_type_id, title, content)
                VALUES (:userId, '11110', 'PLACE', 39, '[테스트] 사진 숨김', '본문')
                """).param("userId", ownerId).update();
        jdbc.sql("""
                INSERT INTO local_post_images (post_id, file_id, sort_order)
                SELECT post_id, :fileId, 1 FROM local_posts WHERE user_id = :userId
                """).param("fileId", fileId).param("userId", ownerId).update();
        String path = "/api/v1/files/" + fileId + "/download";
        String etag = send("GET", path, null).headers().firstValue("etag").orElseThrow();
        assertThat(conditional(path, etag).statusCode()).isEqualTo(304);

        jdbc.sql("UPDATE local_posts SET is_hidden = 1 WHERE user_id = :userId").param("userId", ownerId).update();

        assertError(conditional(path, etag), 404, "FILE_NOT_FOUND");
    }

    private HttpResponse<String> conditional(String path, String etag) throws Exception {
        return http.send(request("GET", path, null).header("If-None-Match", etag).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void partOfAFileCanStillBeRequested() throws Exception {
        String owner = token(newUser());
        String fileId = data(upload(owner, "CHAT", "a.txt", "0123456789".getBytes(StandardCharsets.UTF_8)))
                .path("fileId").asString();
        fileIds.add(Long.parseLong(fileId));
        String path = "/api/v1/files/" + fileId + "/download";

        var part = http.send(request("GET", path, owner).header("Range", "bytes=2-4").build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(part.statusCode()).isEqualTo(206);
        assertThat(part.body()).isEqualTo("234");
        assertThat(part.headers().firstValue("content-range")).contains("bytes 2-4/10");

        assertThat(http.send(request("GET", path, owner).header("Range", "bytes=20-").build(),
                HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(416);
    }

    /** 가입자가 탈퇴한 뒤 끝난 업로드처럼 DB에 기록하지 못하면 디스크에도 남기지 않습니다. */
    @Test
    void uploadOfAMissingMemberLeavesNoFile() throws Exception {
        long before = storedFiles();

        assertThatThrownBy(() -> fileService.upload(Long.MAX_VALUE, FileDomainType.CHAT,
                new MockMultipartFile("file", "a.txt", null, new byte[] {1})))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(storedFiles()).isEqualTo(before);
    }

    private static long storedFiles() throws IOException {
        try (var paths = Files.walk(UPLOAD_DIR)) {
            return paths.filter(Files::isRegularFile).count();
        }
    }

    /** 비로그인으로도 받을 수 있는 사진에 촬영 위치가 남지 않습니다. */
    @Test
    void photosAreServedWithoutLocation() throws Exception {
        String owner = token(newUser());
        byte[] original = ImageSamples.jpegWithGps(6);
        for (String domainType : List.of("LOCAL_POST", "GUIDE_RECRUIT", "CHAT")) {
            JsonNode data = data(upload(owner, domainType, "photo.jpg", original));
            String fileId = data.path("fileId").asString();
            fileIds.add(Long.parseLong(fileId));
            var downloaded = http.send(request("GET", "/api/v1/files/" + fileId + "/download", owner).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertThat(downloaded.statusCode()).isEqualTo(200);
            assertThat(new String(downloaded.body(), StandardCharsets.ISO_8859_1)).contains("Exif")
                    .doesNotContain(ImageSamples.SECRET);
            assertThat(downloaded.body()).hasSize(data.path("fileSize").asInt()).hasSizeLessThan(original.length);
        }
        assertError(upload(owner, "LOCAL_POST", "photo.jpg", new byte[] {1, 2, 3}), 400, "UNSUPPORTED_FILE_TYPE");
    }

    /** 한글은 UTF-8로 한 글자에 3바이트(자모로 분리되면 최대 9바이트)라, 톰캣 기본값(파트 헤더 512바이트)에서는 413이었습니다. */
    @Test
    void longKoreanFileNamesAreAcceptedAndCutTo255Characters() throws Exception {
        String owner = token(newUser());

        String composed = "각".repeat(251) + ".txt";
        assertThat(uploadedName(owner, composed)).isEqualTo(composed);

        // macOS처럼 자모로 분리된(NFD) 255자 이름은 765글자가 되어 확장자를 남기고 255글자로 줄입니다.
        String decomposed = Normalizer.normalize("각".repeat(255), Normalizer.Form.NFD) + ".txt";
        assertThat(decomposed).hasSize(769);
        assertThat(uploadedName(owner, decomposed)).isEqualTo(decomposed.substring(0, 251) + ".txt");

        assertError(upload(owner, "CHAT", "각".repeat(2000) + ".txt", new byte[] {1}), 413, "PAYLOAD_TOO_LARGE");
    }

    /** 이어 보기 조건은 삭제 대기 시각과 파일 ID를 함께 봅니다. 가장 오래된 시각으로 표시해 다른 행과 섞이지 않게 합니다. */
    @Test
    void pendingDeletesAreReadOldestFirstAfterTheGivenFile() throws Exception {
        String owner = token(newUser());
        List<Long> ids = new ArrayList<>();
        for (String name : List.of("a.txt", "b.txt", "c.txt")) {
            uploadedName(owner, name);
            ids.add(fileIds.getLast());
        }
        // c가 가장 오래됐고, a와 b는 시각이 같습니다.
        jdbc.sql("UPDATE files SET pending_delete_at = '2000-01-02 00:00:00' WHERE file_id IN (:ids)")
                .param("ids", ids.subList(0, 2)).update();
        jdbc.sql("UPDATE files SET pending_delete_at = '2000-01-01 00:00:00' WHERE file_id = :id")
                .param("id", ids.get(2)).update();

        List<Long> seen = new ArrayList<>();
        StoredFile after = null;
        for (int i = 0; i < 3; i++) {
            after = files.findPendingDelete(after, 1).getFirst();
            seen.add(after.getFileId());
        }
        assertThat(seen).containsExactly(ids.get(2), ids.get(0), ids.get(1));
    }

    private String uploadedName(String token, String filename) throws Exception {
        JsonNode data = data(upload(token, "CHAT", filename, new byte[] {1}));
        fileIds.add(Long.parseLong(data.path("fileId").asString()));
        return data.path("originalName").asString();
    }

    private HttpResponse<String> upload(String token, String domainType, String filename, byte[] content)
            throws Exception {
        String boundary = "masil-" + UUID.randomUUID();
        var body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"domainType\"\r\n\r\n" + domainType
                + "\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + filename
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(content);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/files"))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private long newUser() {
        LocalDateTime now = LocalDateTime.now();
        long id = users.signUp("google", UUID.randomUUID().toString(), "파일회원", now, now).getUserId();
        userIds.add(id);
        return id;
    }

    private String token(long userId) {
        return sessions.open(userId).getAccessToken();
    }

    private HttpRequest.Builder request(String method, String path, String token) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .method(method, HttpRequest.BodyPublishers.noBody());
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return request;
    }

    private HttpResponse<String> send(String method, String path, String token) throws Exception {
        return http.send(request(method, path, token).build(), HttpResponse.BodyHandlers.ofString());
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
            return Files.createTempDirectory("masil-file-api-test");
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
