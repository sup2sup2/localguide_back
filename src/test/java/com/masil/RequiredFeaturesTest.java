package com.masil;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.CookieManager;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.test.context.ActiveProfiles;

import com.masil.auth.oauth.OAuthProviders;
import com.masil.auth.service.AuthService;
import com.masil.user.service.UserService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties =
        "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=")
@ActiveProfiles("local")
@Import(RequiredFeaturesTest.StubConfiguration.class)
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
class RequiredFeaturesTest {
    @LocalServerPort
    int port;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    ObjectMapper json;

    @Autowired
    UserService users;

    @Autowired
    AuthService sessions;

    @Autowired
    StubProvider stub;

    private final HttpClient browser = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

    @Test
    void publicCatalogAppliesCombinedFiltersAndDoesNotExposeHiddenPlaces() throws Exception {
        jdbc.sql("""
                INSERT INTO regions (region_code, sido_code, sido_name, sigungu_code, sigungu_name, level)
                VALUES ('99', '99', '필수기능 테스트시', NULL, NULL, 1),
                       ('99110', '99', '필수기능 테스트시', '99110', '테스트구', 2)
                ON DUPLICATE KEY UPDATE region_code = regions.region_code
                """).update();
        jdbc.sql("""
                INSERT INTO tour_spots (spot_id, content_id, content_type_id, region_code, title, show_flag, synced_at)
                VALUES (-1001, '-1001', 12, '99110', '산책 100%_코스', 1, CURRENT_TIMESTAMP),
                       (-1002, '-1002', 12, '99110', '산책 100XY코스', 1, CURRENT_TIMESTAMP),
                       (-1003, '-1003', 12, '99110', '비공개 코스', 0, CURRENT_TIMESTAMP)
                ON DUPLICATE KEY UPDATE spot_id = tour_spots.spot_id
                """).update();
        try {
            var matching = get("/api/v1/contents?source=TOUR&contentTypeId=12&keyword=100%25_&sort=title"
                    + "&sidoCode=99&sigunguCode=99110");
            assertThat(matching.statusCode()).isEqualTo(200);
            var page = data(matching);
            assertThat(page.path("content").size()).isEqualTo(1);
            assertThat(page.path("content").path(0).path("id").asString()).isEqualTo("-1001");
            assertThat(page.path("content").path(0).path("source").asString()).isEqualTo("TOUR");
            assertThat(page.path("content").path(0).path("regionName").asString()).isEqualTo("필수기능 테스트시 테스트구");
            assertThat(page.path("totalElements").asLong()).isEqualTo(1);
            assertThat(data(get("/api/v1/contents?sidoCode=99")).path("totalElements").asLong()).isEqualTo(2);

            assertThat(get("/api/v1/contents?source=LOCAL&sort=likes").body()).contains("골목 끝 작은 식탁");
            var all = json.readTree(get("/api/v1/contents").body());
            assertThat(all.path("success").asBoolean()).isTrue();
            assertThat(all.path("code").asString()).isEqualTo("OK");
            assertThat(all.path("data").path("size").asInt()).isEqualTo(12);
            assertThat(get("/api/v1/contents?size=12").statusCode()).isEqualTo(200);

            var wrongSize = get("/api/v1/contents?size=5");
            assertThat(wrongSize.headers().firstValue("content-type").orElseThrow())
                    .containsIgnoringCase("application/json").containsIgnoringCase("charset=utf-8");
            assertError(wrongSize, 400, "INVALID_PAGE_REQUEST");
            assertError(get("/api/v1/contents?contentTypeId=99"), 400, "INVALID_PAGE_REQUEST");
            assertError(get("/api/v1/contents?source=all"), 400, "INVALID_PAGE_REQUEST");
            assertError(get("/api/v1/contents?sigunguCode=99110"), 400, "INVALID_PAGE_REQUEST");
            assertError(get("/api/v1/contents?sidoCode=11&sigunguCode=99110"), 400, "INVALID_PAGE_REQUEST");
            assertError(get("/api/v1/contents?sidoCode=98"), 400, "INVALID_PAGE_REQUEST");
            assertError(get("/api/v1/contents?size=abc"), 400, "INVALID_REQUEST");
            assertError(get("/api/v1/contents?page=0"), 400, "INVALID_PAGE_REQUEST");
            assertError(get("/api/v1/contents?keyword=" + "가".repeat(101)), 400, "KEYWORD_TOO_LONG");

            assertThat(get("/api/v1/regions/sido").body()).contains("\"sidoCode\":\"99\"");
            assertThat(get("/api/v1/regions/sigungu?sidoCode=99").body()).contains("테스트구", "99110");
            assertError(get("/api/v1/regions/sigungu"), 400, "INVALID_REQUEST");
            assertError(get("/api/v1/regions/sigungu?sidoCode=98"), 400, "INVALID_REQUEST");

            assertError(get("/api/v1/tour-spots/-1003"), 404, "PLACE_NOT_FOUND");
            // AI 소개는 회원만 봅니다.
            assertError(get("/api/v1/tour-spots/-1/guide"), 401, "UNAUTHORIZED");
            assertError(get("/api/v1/contents/unknown-route"), 401, "UNAUTHORIZED");
            assertError(send("POST", "/api/v1/contents", null, null, null, null), 401, "UNAUTHORIZED");
            var sample = data(get("/api/v1/tour-spots/-1"));
            assertThat(sample.path("spotId").asString()).isEqualTo("-1");
            assertThat(sample.path("overview").asString()).contains("개발용 샘플");
            assertThat(sample.path("overviewUnavailable").asBoolean()).isFalse();
        } finally {
            jdbc.sql("DELETE FROM tour_spots WHERE spot_id IN (-1001, -1002, -1003)").update();
            jdbc.sql("DELETE FROM regions WHERE region_code IN ('99110', '99')").update();
        }
    }

    @Test
    void socialSignupRotationNicknameAndWithdrawalUseThePublicApi() throws Exception {
        // A new user gets only a pending sign-up session: no user row, no refresh cookie, nothing in the URL.
        var callback = oauthCallback();
        assertThat(callback.statusCode()).isEqualTo(303);
        assertThat(callback.headers().firstValue("location")).contains("/signup/agreements");
        assertThat(callback.headers().allValues("set-cookie")).noneMatch(cookie -> cookie.startsWith("masil_refresh="));
        assertThat(users.findBySocial("kakao", stub.userId)).isEmpty();
        assertError(agree(true, false, origin()), 400, "INVALID_REQUEST");
        // Declining both discards the pending data; the same session cannot be used again.
        assertThat(data(agree(false, false, origin())).isNull()).isTrue();
        assertError(agree(true, true, origin()), 401, "SIGNUP_SESSION_EXPIRED");
        assertThat(users.findBySocial("kakao", stub.userId)).isEmpty();

        var retry = oauthCallback();
        assertThat(retry.headers().firstValue("location")).contains("/signup/agreements");
        assertError(agree(true, true, "http://example.invalid"), 403, "INVALID_ORIGIN");
        assertError(agree(false, true, origin()), 400, "INVALID_REQUEST");
        var signup = agree(true, true, origin());
        var signedUp = data(signup);
        assertThat(signedUp.path("accessToken").asString()).isNotBlank();
        String setCookie = refreshSetCookie(signup);
        assertThat(setCookie).contains("Path=/api/v1/auth", "HttpOnly", "Secure", "SameSite=Lax", "Max-Age=1209600");
        assertError(agree(true, true, origin()), 401, "SIGNUP_SESSION_EXPIRED");
        var created = users.findBySocial("kakao", stub.userId).orElseThrow();
        assertThat(Long.toString(created.getUserId())).isEqualTo(signedUp.path("userId").asString());
        assertThat(created.getTermsAgreedAt()).isNotNull().isEqualTo(created.getPrivacyAgreedAt());
        String original = setCookie.split(";", 2)[0];
        var wrongOrigin = send("POST", "/api/v1/auth/refresh", original, null, "http://example.invalid", null);
        assertError(wrongOrigin, 403, "INVALID_ORIGIN");
        assertError(send("POST", "/api/v1/auth/refresh", null, null, origin(), null), 401, "INVALID_REFRESH_TOKEN");
        assertThat(behindProxy("https://masil.example").statusCode()).isEqualTo(401);
        assertThat(behindProxy("https://other.example").statusCode()).isEqualTo(403);
        assertThat(behindProxy(origin()).statusCode()).isEqualTo(403);

        var rotation = send("POST", "/api/v1/auth/refresh", original, null, origin(), null);
        assertThat(rotation.statusCode()).isEqualTo(200);
        String refreshed = rotation.headers().firstValue("set-cookie").orElseThrow().split(";", 2)[0];
        var session = data(rotation);
        String access = session.path("accessToken").asString();
        long userId = Long.parseLong(session.path("userId").asString());
        String otherDevice = "masil_refresh=" + sessions.start(userId);
        // Reusing the rotated-out token after the grace period revokes its whole session, including the token issued
        // by the rotation. RefreshTokenGraceTest covers the grace period itself.
        jdbc.sql("UPDATE refresh_tokens SET rotated_at = rotated_at - INTERVAL 11 SECOND WHERE user_id = :id")
                .param("id", userId).update();
        var reused = send("POST", "/api/v1/auth/refresh", original, null, origin(), null);
        assertError(reused, 401, "REFRESH_TOKEN_REUSED");
        assertThat(send("POST", "/api/v1/auth/refresh", refreshed, null, origin(), null).statusCode()).isEqualTo(401);
        assertThat(send("GET", "/api/v1/users/me", null, refreshed.substring(refreshed.indexOf('=') + 1),
                null, null).statusCode()).isEqualTo(401);
        // Unauthenticated and invalid-token requests get the JSON body and keep the Bearer challenge header.
        var anonymous = send("GET", "/api/v1/users/me", null, null, null, null);
        assertError(anonymous, 401, "UNAUTHORIZED");
        assertThat(anonymous.headers().firstValue("www-authenticate").orElseThrow()).startsWith("Bearer");
        var badToken = send("GET", "/api/v1/users/me", null, "not-a-jwt", null, null);
        assertError(badToken, 401, "UNAUTHORIZED");
        assertThat(badToken.headers().firstValue("www-authenticate").orElseThrow()).contains("invalid_token");
        var otherRotation = send("POST", "/api/v1/auth/refresh", otherDevice, null, origin(), null);
        assertThat(otherRotation.statusCode()).isEqualTo(200);
        String otherRefresh = otherRotation.headers().firstValue("set-cookie").orElseThrow().split(";", 2)[0];

        var me = data(send("GET", "/api/v1/users/me", null, access, null, null));
        assertThat(me.path("userId").asString()).isEqualTo(Long.toString(userId));
        assertThat(me.path("nickname").asString()).isEqualTo("새회원");
        assertThat(me.path("provider").asString()).isEqualTo("KAKAO");
        assertError(send("GET", "/api/v1/admin/users", null, access, null, null), 403, "FORBIDDEN");
        assertError(send("PATCH", "/api/v1/users/me/nickname", null, access, null, "not json"), 400, "INVALID_REQUEST");
        assertError(send("GET", "/api/v1/no-such-route", null, access, null, null), 404, "NOT_FOUND");
        assertError(send("PUT", "/api/v1/users/me/nickname", null, access, null, null), 405, "METHOD_NOT_ALLOWED");
        var separateAccount = users.signUp("google", UUID.randomUUID().toString(), "새회원",
                LocalDateTime.now(), LocalDateTime.now());
        assertThat(separateAccount.getNickname()).isEqualTo("새회원#1");
        assertThat(separateAccount.getProvider()).isEqualTo("GOOGLE");
        assertError(send("PATCH", "/api/v1/users/me/nickname", null, access, null,
                "{\"nickname\":\"잘못된 이름\"}"), 400, "INVALID_NICKNAME");
        users.changeNickname(separateAccount.getUserId(), "중복회원");
        assertThat(data(get("/api/v1/users/check-nickname?nickname=" + encode("중복회원"), access))
                .path("available").asBoolean()).isFalse();
        assertThat(data(get("/api/v1/users/check-nickname?nickname=" + encode("새회원"), access))
                .path("available").asBoolean()).isTrue();
        assertError(get("/api/v1/users/check-nickname?nickname=" + encode("a"), access), 400, "INVALID_NICKNAME");
        assertError(send("PATCH", "/api/v1/users/me/nickname", null, access, null, "{\"nickname\":\"중복회원\"}"),
                409, "DUPLICATE_NICKNAME");
        assertThat(data(send("PATCH", "/api/v1/users/me/nickname", null, access, null,
                "{\"nickname\":\"변경된회원\"}")).path("nickname").asString()).isEqualTo("변경된회원");
        assertThat(data(get("/api/v1/users/me/posts", access)).isArray()).isTrue();
        assertThat(data(get("/api/v1/users/me/withdrawal-preview", access)).path("refreshTokens").asLong())
                .isEqualTo(1);

        String relogin = "masil_refresh=" + sessions.start(userId);
        var mismatch = browser.send(HttpRequest.newBuilder(URI.create(origin() + "/api/v1/auth/logout"))
                .POST(HttpRequest.BodyPublishers.noBody()).header("Cookie", relogin).header("Origin", origin())
                .header("X-Masil-Member", "0").build(), HttpResponse.BodyHandlers.ofString());
        assertError(mismatch, 409, "MEMBER_MISMATCH");
        var logout = send("POST", "/api/v1/auth/logout", relogin, null, origin(), null);
        assertThat(logout.statusCode()).isEqualTo(200);
        assertThat(json.readTree(logout.body()).path("success").asBoolean()).isTrue();
        assertThat(send("POST", "/api/v1/auth/refresh", relogin, null, origin(), null).statusCode()).isEqualTo(401);
        var laterRotation = send("POST", "/api/v1/auth/refresh", otherRefresh, null, origin(), null);
        assertThat(laterRotation.statusCode()).isEqualTo(200);
        String laterRefresh = laterRotation.headers().firstValue("set-cookie").orElseThrow().split(";", 2)[0];

        // An existing user signs in directly without the agreement step.
        var returning = oauthCallback();
        assertThat(returning.statusCode()).isEqualTo(303);
        assertThat(returning.headers().firstValue("location")).contains("/?login=success");
        String returningRefresh = refreshSetCookie(returning).split(";", 2)[0];
        var returningRotation = send("POST", "/api/v1/auth/refresh", returningRefresh, null, origin(), null);
        assertThat(data(returningRotation).path("userId").asString()).isEqualTo(Long.toString(userId));

        assertThat(send("DELETE", "/api/v1/users/me", null, access, null, null).statusCode()).isEqualTo(200);
        assertThat(send("GET", "/api/v1/users/me", null, access, null, null).statusCode()).isEqualTo(401);
        assertThat(send("POST", "/api/v1/auth/refresh", laterRefresh, null, origin(), null).statusCode()).isEqualTo(401);
        users.withdraw(separateAccount.getUserId());
    }

    private HttpResponse<String> oauthCallback() throws Exception {
        var start = get("/oauth2/authorization/kakao");
        assertThat(start.statusCode()).isEqualTo(302);
        String location = start.headers().firstValue("location").orElseThrow();
        String state = location.substring(location.indexOf("state=") + "state=".length()).split("&", 2)[0];
        return get("/login/oauth2/code/kakao?code=stub-code&state=" + state);
    }

    /** The session cookie from the callback is sent by the cookie manager, like a browser. */
    private HttpResponse<String> agree(boolean terms, boolean privacy, String origin) throws Exception {
        return send("POST", "/api/v1/auth/agreements", null, null, origin,
                "{\"termsAgreed\":" + terms + ",\"privacyAgreed\":" + privacy + "}");
    }

    private static String refreshSetCookie(HttpResponse<String> response) {
        return response.headers().allValues("set-cookie").stream()
                .filter(cookie -> cookie.startsWith("masil_refresh=")).findFirst().orElseThrow();
    }

    private void assertError(HttpResponse<String> response, int status, String code) throws Exception {
        assertThat(response.statusCode()).isEqualTo(status);
        var body = json.readTree(response.body());
        assertThat(body.path("success").asBoolean()).isFalse();
        assertThat(body.path("code").asString()).isEqualTo(code);
        assertThat(body.path("message").asString()).isNotBlank();
        assertThat(body.path("data").isNull()).isTrue();
    }

    private JsonNode data(HttpResponse<String> response) throws Exception {
        assertThat(response.statusCode()).isEqualTo(200);
        var body = json.readTree(response.body());
        assertThat(body.path("success").asBoolean()).isTrue();
        return body.path("data");
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private HttpResponse<String> behindProxy(String origin) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(origin() + "/api/v1/auth/refresh"))
                .POST(HttpRequest.BodyPublishers.noBody())
                .header("X-Forwarded-Proto", "https").header("X-Forwarded-Host", "masil.example")
                .header("X-Forwarded-Port", "443").header("Origin", origin);
        return browser.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path) throws Exception {
        return send("GET", path, null, null, null, null);
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        return send("GET", path, null, token, null, null);
    }

    private HttpResponse<String> send(String method, String path, String cookie, String token, String origin,
                                      String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(origin() + path)).method(method, body == null
                ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (cookie != null) request.header("Cookie", cookie);
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (origin != null) request.header("Origin", origin);
        if (body != null) request.header("Content-Type", "application/json");
        return browser.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String origin() {
        return "http://127.0.0.1:" + port;
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class StubConfiguration {
        @Bean
        StubProvider stubProvider() throws IOException {
            return new StubProvider();
        }

        @Bean
        @Primary
        OAuthProviders stubRegistrations(StubProvider stub) {
            return new OAuthProviders("", "", "", "") {
                @Override public List<String> ids() { return List.of("kakao"); }
                @Override public Iterator<ClientRegistration> iterator() { return List.of(stub.registration).iterator(); }
                @Override public ClientRegistration findByRegistrationId(String id) {
                    return "kakao".equals(id) ? stub.registration : null;
                }
            };
        }
    }

    static final class StubProvider implements AutoCloseable {
        private final HttpServer server;
        private final ClientRegistration registration;
        private final String userId = UUID.randomUUID().toString();

        StubProvider() throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            server.createContext("/token", exchange -> {
                String form = URLDecoder.decode(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8),
                        StandardCharsets.UTF_8);
                if (form.contains("code=stub-code")) {
                    respond(exchange, 200, "{\"access_token\":\"stub\",\"token_type\":\"Bearer\",\"expires_in\":60}");
                } else {
                    respond(exchange, 400, "{\"error\":\"invalid_grant\"}");
                }
            });
            server.createContext("/me", exchange -> respond(exchange, 200,
                    "{\"id\":\"" + userId + "\",\"kakao_account\":{\"profile\":{\"nickname\":\"새회원\"}}}"));
            server.start();
            registration = ClientRegistration.withRegistrationId("kakao")
                    .clientId("stub").clientSecret("stub-secret").clientName("Stub")
                    .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
                    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                    .authorizationUri(base + "/authorize").tokenUri(base + "/token")
                    .userInfoUri(base + "/me").userNameAttributeName("id").build();
        }

        private static void respond(HttpExchange exchange, int status, String data) throws IOException {
            byte[] bytes = data.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            exchange.sendResponseHeaders(status, bytes.length);
            try (var output = exchange.getResponseBody()) {
                output.write(bytes);
            }
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
