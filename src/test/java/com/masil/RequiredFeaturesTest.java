package com.masil;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.CookieManager;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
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
import com.masil.member.service.MemberService;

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
    MemberService members;

    @Autowired
    AuthService sessions;

    private final HttpClient browser = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

    @Test
    void publicCatalogAppliesCombinedFiltersAndDoesNotExposeHiddenPlaces() throws Exception {
        jdbc.sql("""
                INSERT INTO tour_place (content_id, title, region_name, district_name, content_type, visible)
                VALUES (-1001, '산책 100%_코스', '필수기능 테스트시', '테스트구', 12, TRUE),
                       (-1002, '산책 100XY코스', '필수기능 테스트시', '테스트구', 12, TRUE),
                       (-1003, '비공개 코스', '필수기능 테스트시', '테스트구', 12, FALSE)
                ON DUPLICATE KEY UPDATE content_id = tour_place.content_id
                """).update();
        try {
            var matching = get("/api/contents?source=tour&type=12&keyword=100%25_&sort=name");
            assertThat(matching.statusCode()).isEqualTo(200);
            var items = json.readTree(matching.body()).path("items");
            assertThat(items.size()).isEqualTo(1);
            assertThat(items.path(0).path("contentId").asLong()).isEqualTo(-1001);
            assertThat(get("/api/contents?source=local&sort=likes").body()).contains("골목 끝 작은 식탁");
            assertThat(get("/api/contents?type=99").statusCode()).isEqualTo(400);
            var small = json.readTree(get("/api/contents?size=5").body());
            assertThat(small.path("size").asInt()).isEqualTo(5);
            assertThat(small.path("items").size()).isLessThanOrEqualTo(5);
            assertThat(json.readTree(get("/api/contents").body()).path("size").asInt()).isEqualTo(12);
            assertThat(get("/api/contents?size=50").statusCode()).isEqualTo(200);
            var tooLarge = get("/api/contents?size=51");
            assertThat(tooLarge.statusCode()).isEqualTo(400);
            assertThat(tooLarge.headers().firstValue("content-type").orElseThrow()).containsIgnoringCase("application/json")
                    .containsIgnoringCase("charset=utf-8");
            assertError(tooLarge, 400, "INVALID_PAGE_REQUEST");
            assertError(get("/api/contents?size=abc"), 400, "INVALID_REQUEST");
            assertThat(get("/api/contents?size=0").statusCode()).isEqualTo(400);
            assertThat(get("/api/contents?page=1000").statusCode()).isEqualTo(200);
            assertThat(get("/api/contents?page=1001").statusCode()).isEqualTo(400);
            assertThat(get("/api/regions").body()).contains("테스트구");
            assertThat(get("/api/places/-1003").statusCode()).isEqualTo(404);
            assertError(get("/api/places/-1003"), 404, "PLACE_NOT_FOUND");
            assertError(get("/api/contents/unknown-route"), 401, "UNAUTHORIZED");
            assertError(send("POST", "/api/contents", null, null, null, null), 401, "UNAUTHORIZED");
            assertThat(get("/api/places/-1").body()).contains("개발용 샘플");
        } finally {
            jdbc.sql("DELETE FROM tour_place WHERE content_id IN (-1001, -1002, -1003)").update();
        }
    }

    @Test
    void socialSignupRotationNicknameAndWithdrawalUseThePublicApi() throws Exception {
        var start = get("/oauth2/authorization/kakao");
        assertThat(start.statusCode()).isEqualTo(302);
        String location = start.headers().firstValue("location").orElseThrow();
        String state = location.substring(location.indexOf("state=") + "state=".length()).split("&", 2)[0];
        var callback = get("/login/oauth2/code/kakao?code=stub-code&state=" + state);
        assertThat(callback.statusCode()).isEqualTo(303);
        assertThat(callback.headers().firstValue("location")).contains("/?login=success");
        String setCookie = callback.headers().allValues("set-cookie").stream()
                .filter(cookie -> cookie.startsWith("masil_refresh=")).findFirst().orElseThrow();
        assertThat(setCookie).contains("HttpOnly", "Secure", "SameSite=Lax", "Max-Age=1209600");
        String original = setCookie.split(";", 2)[0];
        var wrongOrigin = send("POST", "/api/auth/refresh", original, null, "http://example.invalid", null);
        assertThat(wrongOrigin.statusCode()).isEqualTo(403);
        assertError(wrongOrigin, 403, "INVALID_ORIGIN");
        assertError(send("POST", "/api/auth/refresh", null, null, origin(), null), 401, "INVALID_REFRESH_TOKEN");
        assertThat(behindProxy("https://masil.example").statusCode()).isEqualTo(401);
        assertThat(behindProxy("https://other.example").statusCode()).isEqualTo(403);
        assertThat(behindProxy(origin()).statusCode()).isEqualTo(403);

        var rotation = send("POST", "/api/auth/refresh", original, null, origin(), null);
        assertThat(rotation.statusCode()).isEqualTo(200);
        String refreshed = rotation.headers().firstValue("set-cookie").orElseThrow().split(";", 2)[0];
        var session = json.readTree(rotation.body());
        String access = session.path("accessToken").asString();
        long memberId = Long.parseLong(session.path("memberId").asString());
        String otherDevice = "masil_refresh=" + sessions.start(memberId);
        // Reusing the rotated-out token revokes its whole session, including the token issued by the rotation.
        var reused = send("POST", "/api/auth/refresh", original, null, origin(), null);
        assertThat(reused.statusCode()).isEqualTo(401);
        assertError(reused, 401, "REFRESH_TOKEN_REUSED");
        assertThat(send("POST", "/api/auth/refresh", refreshed, null, origin(), null).statusCode()).isEqualTo(401);
        assertThat(send("GET", "/api/members/me", null, refreshed.substring(refreshed.indexOf('=') + 1),
                null, null).statusCode()).isEqualTo(401);
        // Unauthenticated and invalid-token requests get the JSON body and keep the Bearer challenge header.
        var anonymous = send("GET", "/api/members/me", null, null, null, null);
        assertError(anonymous, 401, "UNAUTHORIZED");
        assertThat(anonymous.headers().firstValue("www-authenticate").orElseThrow()).startsWith("Bearer");
        var badToken = send("GET", "/api/members/me", null, "not-a-jwt", null, null);
        assertError(badToken, 401, "UNAUTHORIZED");
        assertThat(badToken.headers().firstValue("www-authenticate").orElseThrow()).contains("invalid_token");
        var otherRotation = send("POST", "/api/auth/refresh", otherDevice, null, origin(), null);
        assertThat(otherRotation.statusCode()).isEqualTo(200);
        String otherRefresh = otherRotation.headers().firstValue("set-cookie").orElseThrow().split(";", 2)[0];

        assertThat(send("GET", "/api/members/me", null, access, null, null).body()).contains("새회원", "kakao");
        assertError(send("GET", "/api/admin/users", null, access, null, null), 403, "FORBIDDEN");
        assertError(send("PATCH", "/api/members/me/nickname", null, access, null, "not json"), 400, "INVALID_REQUEST");
        assertError(send("GET", "/api/no-such-route", null, access, null, null), 404, "NOT_FOUND");
        assertError(send("PUT", "/api/members/me/nickname", null, access, null, null), 405, "METHOD_NOT_ALLOWED");
        var separateAccount = members.signIn("google", UUID.randomUUID().toString(), "새회원");
        assertThat(separateAccount.nickname()).isEqualTo("새회원#1");
        var invalidNickname = send("PATCH", "/api/members/me/nickname", null, access, null,
                "{\"nickname\":\"잘못된 이름\"}");
        assertThat(invalidNickname.statusCode()).isEqualTo(400);
        assertError(invalidNickname, 400, "INVALID_NICKNAME");
        members.changeNickname(separateAccount.id(), "중복회원");
        var duplicate = send("PATCH", "/api/members/me/nickname", null, access, null, "{\"nickname\":\"중복회원\"}");
        assertThat(duplicate.statusCode()).isEqualTo(409);
        assertError(duplicate, 409, "DUPLICATE_NICKNAME");
        assertThat(send("PATCH", "/api/members/me/nickname", null, access, null,
                "{\"nickname\":\"변경된회원\"}").body()).contains("변경된회원");
        assertThat(send("GET", "/api/members/me/withdrawal-preview", null, access, null, null).body())
                .contains("\"refreshTokens\":1");

        String relogin = "masil_refresh=" + sessions.start(memberId);
        var mismatch = browser.send(HttpRequest.newBuilder(URI.create(origin() + "/api/auth/logout"))
                .POST(HttpRequest.BodyPublishers.noBody()).header("Cookie", relogin).header("Origin", origin())
                .header("X-Masil-Member", "0").build(), HttpResponse.BodyHandlers.ofString());
        assertError(mismatch, 409, "MEMBER_MISMATCH");
        assertThat(send("POST", "/api/auth/logout", relogin, null, origin(), null).statusCode()).isEqualTo(204);
        assertThat(send("POST", "/api/auth/refresh", relogin, null, origin(), null).statusCode()).isEqualTo(401);
        var laterRotation = send("POST", "/api/auth/refresh", otherRefresh, null, origin(), null);
        assertThat(laterRotation.statusCode()).isEqualTo(200);
        String laterRefresh = laterRotation.headers().firstValue("set-cookie").orElseThrow().split(";", 2)[0];

        assertThat(send("DELETE", "/api/members/me", null, access, null, null).statusCode()).isEqualTo(204);
        assertThat(send("GET", "/api/members/me", null, access, null, null).statusCode()).isEqualTo(401);
        assertThat(send("POST", "/api/auth/refresh", laterRefresh, null, origin(), null).statusCode()).isEqualTo(401);
        members.withdraw(separateAccount.id());
    }

    private void assertError(HttpResponse<String> response, int status, String code) throws Exception {
        assertThat(response.statusCode()).isEqualTo(status);
        var body = json.readTree(response.body());
        assertThat(body.path("status").asInt()).isEqualTo(status);
        assertThat(body.path("code").asString()).isEqualTo(code);
        assertThat(body.path("message").asString()).isNotBlank();
    }

    private HttpResponse<String> behindProxy(String origin) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(origin() + "/api/auth/refresh"))
                .POST(HttpRequest.BodyPublishers.noBody())
                .header("X-Forwarded-Proto", "https").header("X-Forwarded-Host", "masil.example")
                .header("X-Forwarded-Port", "443").header("Origin", origin);
        return browser.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path) throws Exception {
        return send("GET", path, null, null, null, null);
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

        StubProvider() throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            String user = UUID.randomUUID().toString();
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
                    "{\"id\":\"" + user + "\",\"kakao_account\":{\"profile\":{\"nickname\":\"새회원\"}}}"));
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
