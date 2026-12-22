package com.masil.file;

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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.masil.auth.service.AuthService;
import com.masil.file.dao.FileDao;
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
        assertThat(UPLOAD_DIR.resolve(storagePath)).doesNotExist();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM files WHERE file_id = :id").param("id", fileId)
                .query(Long.class).single()).isZero();
        assertError(send("GET", path, owner), 404, "FILE_NOT_FOUND");
    }

    @Test
    void pendingDeleteBlocksDownloadAndInvalidUploadsAreRejected() throws Exception {
        long ownerId = newUser();
        String owner = token(ownerId);

        String fileId = data(upload(owner, "LOCAL_POST", "photo.PNG", new byte[] {(byte) 0x89, 'P', 'N', 'G'}))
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
