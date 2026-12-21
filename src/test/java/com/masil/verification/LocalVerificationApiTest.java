package com.masil.verification;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.masil.auth.service.AuthService;
import com.masil.user.service.UserService;
import com.masil.verification.service.LocalVerificationQueryService;
import com.masil.verification.service.LocalVerificationService;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 현지인 인증 API를 실제 서버·MySQL로 돌려 봅니다. TMAP은 같은 모양으로 답하는 가짜 서버입니다.
 * 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=",
        "masil.tmap.app-key=test-key"})
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
class LocalVerificationApiTest {
    private static final String SEOUL_JUNGGU = """
            {"addressInfo":{"fullAddress":"서울특별시 중구 명동,서울특별시 중구 명동1가,서울특별시 중구 명동길 14",
              "addressType":"A10","city_do":"서울특별시","gu_gun":"중구","legalDongCode":"1114010100"}}
            """;
    private static final String GWANGJU_DONGGU = """
            {"addressInfo":{"fullAddress":"광주광역시 동구 충장동,광주광역시 동구 충장로1가",
              "addressType":"A10","city_do":"광주광역시","gu_gun":"동구","legalDongCode":"2911010100"}}
            """;
    private static final FakeTmap TMAP = FakeTmap.start();

    @LocalServerPort
    int port;

    @Autowired
    UserService users;

    @Autowired
    AuthService sessions;

    @Autowired
    LocalVerificationQueryService queryService;

    @Autowired
    LocalVerificationService verificationService;

    @Autowired
    ApplicationContext context;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    ObjectMapper json;

    private final HttpClient http = HttpClient.newHttpClient();
    private final List<Long> userIds = new ArrayList<>();

    @DynamicPropertySource
    static void tmap(DynamicPropertyRegistry registry) {
        registry.add("masil.tmap.base-url", TMAP::baseUrl);
    }

    @AfterEach
    void cleanUp() {
        // 회원을 지우면 local_verifications는 FK(ON DELETE CASCADE)로 함께 지워집니다.
        userIds.forEach(id -> jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", id).update());
        TMAP.status = 200;
    }

    @AfterAll
    static void stopTmap() {
        TMAP.server.stop(0);
    }

    @Test
    void verifyReplaceAndExpireFlow() throws Exception {
        long userId = newUser();
        String token = token(userId);

        JsonNode none = data(send("GET", "/api/v1/local-verifications/me", token, null));
        assertThat(none.path("verified").asBoolean()).isFalse();
        assertThat(none.path("regionCode").isNull()).isTrue();
        assertThat(none.path("expired").isNull()).isTrue();

        TMAP.response = SEOUL_JUNGGU;
        JsonNode verified = data(send("POST", "/api/v1/local-verifications", token,
                "{\"lat\":37.5636,\"lng\":126.9826,\"regionCode\":\"11140\"}"));
        assertThat(verified.path("verified").asBoolean()).isTrue();
        assertThat(verified.path("expired").asBoolean()).isFalse();
        assertThat(verified.path("regionCode").asString()).isEqualTo("11140");
        assertThat(verified.path("sidoName").asString()).isEqualTo("서울특별시");
        assertThat(verified.path("sigunguName").asString()).isEqualTo("중구");
        assertThat(TMAP.requestedUri).contains("lat=37.5636").contains("lon=126.9826");
        assertThat(queryService.isVerified(userId, "11140")).isTrue();

        // 좌표 컬럼이 없고 90일 만료입니다.
        assertThat(jdbc.sql("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE()"
                + " AND table_name = 'local_verifications' AND (column_name LIKE '%lat%' OR column_name LIKE '%lng%'"
                + " OR column_name LIKE '%lon%')").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT DATEDIFF(expires_at, verified_at) FROM local_verifications WHERE user_id = :id")
                .param("id", userId).query(Integer.class).single()).isEqualTo(90);

        // 통합 전 광주 코드·이름으로 와도 전남광주통합특별시 동구(12210)로 다시 인증하면 기존 행을 바꿉니다.
        TMAP.response = GWANGJU_DONGGU;
        JsonNode replaced = data(send("POST", "/api/v1/local-verifications", token,
                "{\"lat\":35.1468,\"lng\":126.9189,\"regionCode\":\"12210\"}"));
        assertThat(replaced.path("regionCode").asString()).isEqualTo("12210");
        assertThat(replaced.path("sidoName").asString()).isEqualTo("전남광주통합특별시");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM local_verifications WHERE user_id = :id").param("id", userId)
                .query(Long.class).single()).isEqualTo(1);
        assertThat(queryService.isVerified(userId, "11140")).isFalse();
        assertThat(queryService.isVerified(userId, "12210")).isTrue();

        jdbc.sql("UPDATE local_verifications SET expires_at = :expiresAt WHERE user_id = :id")
                .param("expiresAt", LocalDateTime.now().minusMinutes(1)).param("id", userId).update();
        JsonNode expired = data(send("GET", "/api/v1/local-verifications/me", token, null));
        assertThat(expired.path("verified").asBoolean()).isFalse();
        assertThat(expired.path("expired").asBoolean()).isTrue();
        assertThat(expired.path("regionCode").asString()).isEqualTo("12210");
        assertThat(queryService.isVerified(userId, "12210")).isFalse();
    }

    @Test
    void onlyWriterIsTransactionalProxy() {
        // TMAP을 부르는 서비스는 트랜잭션 프록시가 아니고, 저장 빈만 프록시라 @Transactional이 실제로 적용됩니다.
        assertThat(AopUtils.isAopProxy(verificationService)).isFalse();
        assertThat(AopUtils.isAopProxy(context.getBean("localVerificationWriter"))).isTrue();
    }

    @Test
    void errors() throws Exception {
        String token = token(newUser());
        TMAP.response = SEOUL_JUNGGU;

        assertError(send("POST", "/api/v1/local-verifications", token,
                "{\"lat\":37.5636,\"lng\":126.9826,\"regionCode\":\"26110\"}"), 400, "REGION_MISMATCH");
        assertError(send("POST", "/api/v1/local-verifications", token,
                "{\"lat\":37.5636,\"lng\":126.9826,\"regionCode\":\"99999\"}"), 400, "INVALID_REQUEST");
        assertError(send("POST", "/api/v1/local-verifications", token,
                "{\"lat\":37.5636,\"lng\":126.9826,\"regionCode\":\"11\"}"), 400, "INVALID_REQUEST");
        assertError(send("POST", "/api/v1/local-verifications", token,
                "{\"lat\":10.0,\"lng\":126.9826,\"regionCode\":\"11140\"}"), 400, "INVALID_REQUEST");
        assertError(send("POST", "/api/v1/local-verifications", token,
                "{\"lng\":126.9826,\"regionCode\":\"11140\"}"), 400, "INVALID_REQUEST");
        assertError(send("POST", "/api/v1/local-verifications", token,
                "{\"lat\":\"abc\",\"lng\":126.9826,\"regionCode\":\"11140\"}"), 400, "INVALID_REQUEST");
        assertError(send("POST", "/api/v1/local-verifications", token, ""), 400, "INVALID_REQUEST");

        TMAP.status = 500;
        assertError(send("POST", "/api/v1/local-verifications", token,
                "{\"lat\":37.5636,\"lng\":126.9826,\"regionCode\":\"11140\"}"), 503, "TMAP_UNAVAILABLE");

        assertError(send("GET", "/api/v1/local-verifications/me", null, null), 401, "UNAUTHORIZED");
        assertError(send("POST", "/api/v1/local-verifications", null,
                "{\"lat\":37.5636,\"lng\":126.9826,\"regionCode\":\"11140\"}"), 401, "UNAUTHORIZED");
    }

    private long newUser() {
        LocalDateTime now = LocalDateTime.now();
        long id = users.signUp("google", UUID.randomUUID().toString(), "인증회원", now, now).getUserId();
        userIds.add(id);
        return id;
    }

    private String token(long userId) {
        return sessions.open(userId).getAccessToken();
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

    /** TMAP ReverseGeocoding 대신 정해 둔 응답을 돌려주는 서버입니다. */
    static final class FakeTmap {
        final HttpServer server;
        volatile int status = 200;
        volatile String response = "";
        volatile String requestedUri;

        private FakeTmap(HttpServer server) {
            this.server = server;
        }

        static FakeTmap start() {
            try {
                HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
                FakeTmap fake = new FakeTmap(server);
                server.createContext("/", exchange -> {
                    fake.requestedUri = exchange.getRequestURI().toString();
                    byte[] body = fake.response.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json;charset=utf-8");
                    exchange.sendResponseHeaders(fake.status, body.length == 0 ? -1 : body.length);
                    if (body.length > 0) {
                        exchange.getResponseBody().write(body);
                    }
                    exchange.close();
                });
                server.start();
                return fake;
            } catch (IOException ex) {
                throw new IllegalStateException(ex);
            }
        }

        String baseUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort() + "/tmap";
        }
    }
}
