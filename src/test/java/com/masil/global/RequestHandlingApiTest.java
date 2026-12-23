package com.masil.global;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.MethodParameter;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import com.masil.auth.service.AuthService;
import com.masil.user.service.UserService;
import com.zaxxer.hikari.HikariDataSource;

/**
 * 잘못된 요청, 큰 요청, 느린 DB를 실제 서버·MySQL로 돌려 봅니다. 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다.
 * DB 주소에서 local 프로필의 시간대 설정을 빼서, 배포 환경처럼 공통 설정만으로 한국 시간이 되는지도 함께 봅니다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=",
        "masil.auth.kakao-client-id=test-client",
        // .env에 실제 키가 있어도 외부 API를 부르지 않습니다.
        "masil.tour-api.key=", "masil.tmap.app-key=", "masil.gemini.api-key=", "masil.claude.api-key=",
        "masil.toss.client-key=", "masil.toss.secret-key="})
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
class RequestHandlingApiTest {
    private static final Path MULTIPART_DIR = createMultipartDir();
    /** 있을 리 없는 ID입니다. 형식은 맞아서 서비스까지 갑니다. */
    private static final String MISSING_ID = Long.toString(Long.MAX_VALUE);
    private static final List<String> BROKEN_VALUES = List.of("", "abc", "%zz", "%ff", "%00", "1.5", "-1",
            "99999999999999999999", "2026-13-45", "%ED%95%9C");
    private static final List<String> BROKEN_JSON_VALUES = List.of("null", "\"\"", "\"abc\"", "\"\\u0000\"", "\"\\ud800\"",
            "true", "{}", "[]", "[null]", "[[null]]", "[\"abc\"]", "-1", "1.5", "1e400", "1e-9000000",
            "99999999999999999999", "\"2026-13-45T00:00\"", "\"+999999999-12-31T23:59:59\"", "{\"name\":null}",
            "[{\"sourceType\":null}]", "{\"sourceType\":\"x\"}");

    @LocalServerPort
    int port;

    @Autowired
    UserService users;

    @Autowired
    AuthService sessions;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    HikariDataSource pool;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mappings;

    private final List<Long> userIds = new ArrayList<>();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.servlet.multipart.location", MULTIPART_DIR::toString);
        registry.add("spring.datasource.url",
                () -> "jdbc:mysql://127.0.0.1:" + System.getenv("MASIL_DB_PORT") + "/masil");
    }

    @AfterEach
    void cleanUp() {
        userIds.forEach(id -> jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", id).update());
    }

    @AfterAll
    static void removeMultipartDir() throws IOException {
        try (var paths = Files.walk(MULTIPART_DIR)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    // ---- 큰 요청 ----

    /** 본문을 다 보내기 전에 거부하고, 받은 만큼도 디스크에 쓰지 않습니다. */
    @ParameterizedTest
    @ValueSource(strings = {"POST /api/v1/auth/refresh", "POST /api/v1/auth/agreements", "GET /api/v1/contents",
            "GET /api/v1/files/1/download", "GET /ws-stomp", "GET /login/oauth2/code/kakao",
            "GET /oauth2/authorization/kakao", "POST /api/v1/local-posts"})
    void multipartOutsideTheUploadApiIsRefusedWithoutReadingTheBody(String target) throws Exception {
        try (Socket socket = open()) {
            var out = socket.getOutputStream();
            out.write(multipartHead(target, null, 90_000_000));
            out.write(new byte[1_000_000]);
            out.flush();

            Response response = read(socket, 1_000);

            assertThat(storedParts()).as("multipart temp files").isEmpty();
            assertThat(response.status).as(response.body).isEqualTo(415);
            assertThat(response.body).contains("\"code\":\"UNSUPPORTED_MEDIA_TYPE\"");
            // 계속 보내도 다 받지 않고 연결을 끊습니다(톰캣은 답을 읽을 시간을 주려고 2MB까지만 받아 버립니다).
            assertThatThrownBy(() -> {
                for (int sent = 1; sent < 90; sent++) {
                    out.write(new byte[1_000_000]);
                }
            }).isInstanceOf(IOException.class);
            assertThat(storedParts()).isEmpty();
        }
    }

    @Test
    void anonymousUploadIsRefusedWithoutReadingTheBody() throws Exception {
        try (Socket socket = open()) {
            var out = socket.getOutputStream();
            out.write(multipartHead("POST /api/v1/files", null, 9_000_000));
            out.write(new byte[1_000_000]);
            out.flush();

            Response response = read(socket, 1_000);

            assertThat(storedParts()).isEmpty();
            assertThat(response.status).isEqualTo(401);
        }
    }

    @Test
    void hugeJsonIsABadRequest() throws Exception {
        String member = token(newUser());
        for (int size : List.of(3_000_000, 50_000_000)) {
            byte[] body = ("{\"title\":\"" + "a".repeat(size) + "\"}").getBytes(StandardCharsets.UTF_8);
            Response response = send("POST /api/v1/courses", member, "application/json", body);
            assertThat(response.status).as("%d bytes: %s", size, response.body).isEqualTo(400);
            assertThat(response.body).contains("INVALID_REQUEST");
        }
    }

    /** 허용하는 가장 긴 경로(점 2만 개)는 본문 크기 한도에 걸리지 않습니다. */
    @Test
    void longestCourseRouteIsStillAccepted() throws Exception {
        String member = token(newUser());

        Response saved = send("POST /api/v1/courses", member, "application/json", course(20_000));

        assertThat(saved.status).as(saved.body).isEqualTo(200);
        String courseId = saved.body.replaceAll("(?s).*\"courseId\":\"(\\d+)\".*", "$1");
        Response found = send("GET /api/v1/courses/" + courseId, member, null, new byte[0]);
        assertThat(found.status).isEqualTo(200);
        // 나눠 보낸(chunked) 본문의 길이 표시를 뺍니다.
        assertThat(found.body.replaceAll("\r\n[0-9a-f]+\r\n", "").split("37\\.12345678901234", -1)).hasSize(20_001);
        assertThat(send("POST /api/v1/courses", member, "application/json", course(20_001)).status).isEqualTo(400);
    }

    // ---- 잘못된 요청 ----

    @ParameterizedTest
    @ValueSource(strings = {"GET /api/v1/contents?keyword=%zz", "GET /api/v1/contents?%zz=1",
            "GET /api/v1/contents?keyword=%", "GET /api/v1/regions/sigungu?sidoCode=%zz"})
    void brokenPercentEncodingIsABadRequest(String target) throws Exception {
        Response response = send(target, null, null, new byte[0]);

        assertThat(response.status).as(response.body).isEqualTo(400);
        assertThat(response.body).contains("\"code\":\"INVALID_REQUEST\"");
    }

    @Test
    void brokenMultipartIsABadRequest() throws Exception {
        String member = token(newUser());
        for (String type : List.of("multipart/form-data", "multipart/form-data; boundary=x", "multipart/mixed")) {
            for (String body : List.of("", "not multipart", "--x\r\nContent-Disposition: form-data; name=\"file\"")) {
                Response response = send("POST /api/v1/files?domainType=CHAT", member, type,
                        body.getBytes(StandardCharsets.UTF_8));
                assertThat(response.status).as("%s / %s: %s", type, body, response.body).isIn(400, 415);
            }
        }
    }

    /** 모든 API에 잘못된 값, 본문, 메서드를 하나씩 넣어 500이 없는지 훑습니다. */
    @Test
    void noApiAnswersBrokenInputWithServerError() throws Exception {
        List<String> failures = new ArrayList<>();
        long samples = countSamples();
        int sent = 0;
        for (var entry : mappings.getHandlerMethods().entrySet()) {
            HandlerMethod handler = entry.getValue();
            if (!handler.getBeanType().getName().startsWith("com.masil.")) {
                continue;
            }
            RequestMappingInfo info = entry.getKey();
            String pattern = info.getPatternValues().iterator().next();
            RequestMethod method = info.getMethodsCondition().getMethods().iterator().next();
            // 탈퇴처럼 요청이 실제로 처리되는 API가 있어 API마다 새 회원을 씁니다.
            String member = token(pattern.contains("/admin/") ? newAdmin() : newUser());
            String path = pattern.replaceAll("\\{[^}]+}", MISSING_ID);
            Class<?> bodyType = bodyType(handler);

            for (String request : brokenRequests(method, pattern, path, handler)) {
                sent++;
                collect(failures, request, member, bodyType == null ? null : "application/json", "{}");
            }
            if (bodyType != null) {
                for (String body : brokenBodies(bodyType)) {
                    sent++;
                    collect(failures, method + " " + path, member, "application/json", body);
                }
                sent++;
                collect(failures, method + " " + path, member, "text/plain", "{}");
            }
        }
        assertThat(sent).isGreaterThan(1_000);
        assertThat(failures).isEmpty();
        assertThat(countSamples()).as("local sample rows").isEqualTo(samples);
    }

    private long countSamples() {
        return jdbc.sql("""
                SELECT (SELECT COUNT(*) FROM users WHERE user_id < 0) + (SELECT COUNT(*) FROM local_posts WHERE post_id < 0)
                       + (SELECT COUNT(*) FROM tour_spots WHERE spot_id < 0)
                """).query(Long.class).single();
    }

    private void collect(List<String> failures, String request, String token, String contentType, String body)
            throws IOException {
        Response response = send(request, token, contentType, body.getBytes(StandardCharsets.UTF_8));
        if (response.status == 500 || response.status == 0) {
            failures.add(request + " " + contentType + " " + body + " -> " + response.status);
        }
    }

    private static List<String> brokenRequests(RequestMethod method, String pattern, String path,
                                               HandlerMethod handler) {
        List<String> requests = new ArrayList<>();
        if (pattern.contains("{")) {
            // -1은 local 샘플 회원·글·관광지의 ID라 주소에 넣으면 관리자 API가 실제로 지웁니다.
            BROKEN_VALUES.stream().filter(value -> !value.isEmpty() && !value.equals("-1"))
                    .forEach(value -> requests.add(method + " " + pattern.replaceAll("\\{[^}]+}", value)));
        }
        for (MethodParameter parameter : handler.getMethodParameters()) {
            if (parameter.hasParameterAnnotation(RequestParam.class)
                    || parameter.getParameterAnnotations().length == 0
                            && BeanUtils.isSimpleValueType(parameter.getParameterType())) {
                parameter.initParameterNameDiscovery(new DefaultParameterNameDiscoverer());
                BROKEN_VALUES.forEach(value -> requests.add(method + " " + path + "?" + parameter.getParameterName()
                        + "=" + value));
            }
        }
        requests.add(method + " " + path + "?%zz=%zz");
        requests.add("PROPFIND " + path);
        for (RequestMethod other : RequestMethod.values()) {
            // 같은 주소의 다른 API는 그 API의 차례에 봅니다. 여기서는 본문 없이 부릅니다.
            if (other != method && other != RequestMethod.DELETE && other != RequestMethod.TRACE) {
                requests.add(other + " " + path);
            }
        }
        return requests;
    }

    /** 본문 전체가 잘못된 경우와, DTO의 필드 하나만 잘못된 경우입니다. */
    private static List<String> brokenBodies(Class<?> bodyType) {
        List<String> bodies = new ArrayList<>(List.of("", " ", "{", "}", "nul", "{\"a\":", "\u0000", "{\"a\":1}}",
                "[".repeat(5_000)));
        bodies.addAll(BROKEN_JSON_VALUES);
        Arrays.stream(bodyType.getDeclaredFields()).filter(field -> !field.isSynthetic()).forEach(field ->
                BROKEN_JSON_VALUES.forEach(value -> bodies.add("{\"" + field.getName() + "\":" + value + "}")));
        return bodies;
    }

    private static Class<?> bodyType(HandlerMethod handler) {
        return Arrays.stream(handler.getMethodParameters())
                .filter(parameter -> parameter.hasParameterAnnotation(RequestBody.class))
                .<Class<?>>map(MethodParameter::getParameterType).findFirst().orElse(null);
    }

    // ---- DB 연결 ----

    /** local이 아닌 환경처럼 DB 주소에 시간대가 없어도 서버와 DB가 같은 한국 시각을 씁니다. */
    @Test
    void serverAndDatabaseUseKoreanTimeWithoutUrlParameters() {
        assertThat(jdbc.sql("SELECT @@session.time_zone").query(String.class).single()).isEqualTo("+09:00");
        LocalDateTime db = jdbc.sql("SELECT CURRENT_TIMESTAMP").query(LocalDateTime.class).single();
        LocalDateTime korea = LocalDateTime.now(ZoneId.of("Asia/Seoul"));
        assertThat(Duration.between(db, korea).abs()).isLessThan(Duration.ofSeconds(5));
        assertThat(Duration.between(LocalDateTime.now(), korea).abs()).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    void connectionsGiveUpInsteadOfWaitingForever() throws Exception {
        assertThat(pool.getConnectionTimeout()).isEqualTo(10_000);
        assertThat(jdbc.sql("SELECT @@session.innodb_lock_wait_timeout").query(Long.class).single()).isEqualTo(10);
        try (Connection connection = pool.getConnection()) {
            assertThat(connection.getNetworkTimeout()).isEqualTo(60_000);
        }
    }

    /** 남이 잡은 행을 기다리다 10초쯤 뒤 실패하고, 연결을 돌려줍니다. */
    @Test
    void requestWaitingForALockedRowFailsAndReturnsItsConnection() throws Exception {
        long userId = newUser();
        String member = token(userId);
        try (Connection holder = pool.getConnection()) {
            holder.setAutoCommit(false);
            try (var statement = holder.createStatement()) {
                statement.executeQuery("SELECT * FROM users WHERE user_id = " + userId + " FOR UPDATE").close();
            }
            long started = System.nanoTime();
            Response response = send("PATCH /api/v1/users/me/nickname", member, "application/json",
                    "{\"nickname\":\"잠금확인\"}".getBytes(StandardCharsets.UTF_8));

            assertThat(response.status).isEqualTo(500);
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isBetween(Duration.ofSeconds(8),
                    Duration.ofSeconds(14));
            holder.rollback();
        }
        assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
    }

    // ---- 도우미: 깨진 주소를 그대로 보내려고 소켓을 직접 씁니다 ----

    private Socket open() throws IOException {
        Socket socket = new Socket("127.0.0.1", port);
        socket.setSoTimeout(60_000);
        return socket;
    }

    private Response send(String target, String token, String contentType, byte[] body) throws IOException {
        try (Socket socket = open()) {
            var out = socket.getOutputStream();
            try {
                out.write((target + " HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\nConnection: close\r\n"
                        + "Origin: http://127.0.0.1:" + port + "\r\n"
                        + (token == null ? "" : "Authorization: Bearer " + token + "\r\n")
                        + (contentType == null ? "" : "Content-Type: " + contentType + "\r\n")
                        + "Content-Length: " + body.length + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                out.write(body);
                out.flush();
            } catch (IOException ignored) {
                // 서버가 본문을 다 받지 않고 답한 뒤 닫을 수 있습니다. 답은 그대로 읽습니다.
            }
            return read(socket, 60_000);
        }
    }

    private byte[] multipartHead(String target, String token, long length) {
        return (target + " HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\n"
                + (token == null ? "" : "Authorization: Bearer " + token + "\r\n")
                + "Content-Type: multipart/form-data; boundary=x\r\nContent-Length: " + length + "\r\n\r\n"
                + "--x\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.bin\"\r\n\r\n")
                .getBytes(StandardCharsets.UTF_8);
    }

    private static Response read(Socket socket, int timeoutMillis) throws IOException {
        socket.setSoTimeout(timeoutMillis);
        var received = new ByteArrayOutputStream();
        InputStream in = socket.getInputStream();
        byte[] buffer = new byte[65_536];
        try {
            int count;
            while ((count = in.read(buffer)) >= 0) {
                received.write(buffer, 0, count);
            }
        } catch (SocketTimeoutException ex) {
            // 답이 없거나 연결이 열려 있습니다.
        } catch (IOException ex) {
            // 서버가 끊었습니다. 그때까지 받은 답을 씁니다.
        }
        String text = received.toString(StandardCharsets.UTF_8);
        return new Response(text.startsWith("HTTP/1.1 ") ? Integer.parseInt(text.substring(9, 12)) : 0, text);
    }

    private static List<Path> storedParts() throws IOException {
        try (var paths = Files.walk(MULTIPART_DIR)) {
            return paths.filter(Files::isRegularFile).toList();
        }
    }

    private static byte[] course(int points) {
        String point = "[127.12345678901234,37.12345678901234]";
        String place = "{\"name\":\"곳\",\"lat\":37.5,\"lng\":127.0}";
        return ("{\"title\":\"긴 경로\",\"departure\":" + place + ",\"arrival\":" + place
                + ",\"departureTime\":\"2026-12-23T10:00:00\",\"travelMode\":\"CAR\",\"stops\":[],\"routePolyline\":["
                + String.join(",", Collections.nCopies(points, point)) + "]}")
                .getBytes(StandardCharsets.UTF_8);
    }

    private long newUser() {
        LocalDateTime now = LocalDateTime.now();
        long id = users.signUp("google", UUID.randomUUID().toString(), "요청" + userIds.size(), now, now).getUserId();
        userIds.add(id);
        return id;
    }

    private long newAdmin() {
        long id = newUser();
        jdbc.sql("UPDATE users SET role = 'ADMIN' WHERE user_id = :id").param("id", id).update();
        return id;
    }

    private String token(long userId) {
        return sessions.open(userId).getAccessToken();
    }

    private static Path createMultipartDir() {
        try {
            return Files.createTempDirectory("masil-multipart-test");
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static final class Response {
        private final int status;
        private final String body;

        private Response(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }
}
