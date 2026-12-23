package com.masil.auth.oauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenDecoderFactory;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationExchange;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationResponse;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoderFactory;
import org.springframework.security.oauth2.jwt.JwtException;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

/** 받은 글자를 그대로 남기는 가짜 로그인 서버로, 요청이 Spring Security의 기본 클라이언트와 같은지와 제한 시간을 확인합니다. */
class OAuthClientsTest {
    private static final Duration TIMEOUT = Duration.ofMillis(700);
    private static final String TOKEN = "{\"access_token\":\"at\",\"token_type\":\"bearer\",\"expires_in\":100,\"scope\":\"openid profile\"}";

    /** 한 글자씩 흘려보냅니다. 읽기 하나하나는 제한 시간 안에 끝납니다. */
    private enum Mode { NORMAL, HANG, DRIP, DRIP_HEADERS }

    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final List<Socket> sockets = new CopyOnWriteArrayList<>();
    private volatile Mode mode = Mode.NORMAL;
    private volatile int status = 200;
    private volatile String body = "{}";
    private ServerSocket server;
    private OAuthClients clients;

    @BeforeEach
    void setUp() throws IOException {
        server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        Thread.ofVirtual().start(() -> {
            while (!server.isClosed()) {
                try {
                    Socket socket = server.accept();
                    sockets.add(socket);
                    Thread.ofVirtual().start(() -> answer(socket));
                } catch (IOException ex) {
                    return;
                }
            }
        });
        clients = new OAuthClients(TIMEOUT);
    }

    @AfterEach
    void tearDown() throws IOException {
        server.close();
        for (Socket socket : sockets) {
            socket.close();
        }
    }

    // ---- 요청 형식 ----

    @Test
    void tokenRequestsAreTheSameAsTheDefaultClient() {
        body = TOKEN;
        for (ClientRegistration registration : List.of(kakao("secret"), kakao(""), google())) {
            var standard = new RestClientAuthorizationCodeTokenResponseClient();
            assertThat(standard.getTokenResponse(grant(registration)).getAccessToken().getTokenValue()).isEqualTo("at");
            var token = clients.tokens().getTokenResponse(grant(registration));
            assertThat(token.getAccessToken().getTokenValue()).isEqualTo("at");
            assertThat(token.getAccessToken().getScopes()).containsExactlyInAnyOrder("openid", "profile");
            assertSameRequests();
        }
    }

    /** User-Agent까지 같습니다. Connection은 HTTP/1.1의 기본값(keep-alive)이라 JDK HttpClient가 따로 적지 않습니다. */
    @Test
    void userInfoRequestsAreTheSameAsTheDefaultClient() {
        body = "{\"id\":42,\"sub\":\"g-1\",\"name\":\"이름\"}";
        assertThat(new DefaultOAuth2UserService().loadUser(user(kakao("secret"))).getName()).isEqualTo("42");
        assertThat(clients.users().loadUser(user(kakao("secret"))).getName()).isEqualTo("42");
        assertSameRequests();

        assertThat(new OidcUserService().loadUser(oidcUser()).getName()).isEqualTo("g-1");
        var user = clients.oidcUsers().loadUser(oidcUser());
        assertThat(user.getName()).isEqualTo("g-1");
        assertThat(user.getAttributes()).containsEntry("name", "이름");
        assertSameRequests();
    }

    @Test
    void idTokensAreCheckedLikeTheDefaultDecoder() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair key = generator.generateKeyPair();
        RSAPublicKey publicKey = (RSAPublicKey) key.getPublic();
        body = "{\"keys\":[{\"kty\":\"RSA\",\"alg\":\"RS256\",\"use\":\"sig\",\"kid\":\"k\",\"n\":\"%s\",\"e\":\"%s\"}]}"
                .formatted(base64(publicKey.getModulus().toByteArray()), base64(publicKey.getPublicExponent().toByteArray()));
        JwtDecoderFactory<ClientRegistration> standard = new OidcIdTokenDecoderFactory();
        String valid = idToken(key, "client", "https://accounts.google.com", 100);

        Jwt expected = standard.createDecoder(google()).decode(valid);
        Jwt actual = clients.idTokens().createDecoder(google()).decode(valid);
        assertThat(actual.getClaims()).isEqualTo(expected.getClaims());
        assertSameRequests();

        KeyPair other = generator.generateKeyPair();
        for (String invalid : List.of(idToken(key, "other", "https://accounts.google.com", 100),
                idToken(key, "client", "https://evil.example", 100),
                idToken(key, "client", "https://accounts.google.com", -1000),
                idToken(other, "client", "https://accounts.google.com", 100))) {
            for (var factory : List.of(standard, clients.idTokens())) {
                assertThatThrownBy(() -> factory.createDecoder(google()).decode(invalid))
                        .isInstanceOf(JwtException.class);
            }
        }
    }

    // ---- 제한 시간과 잘못된 답 ----

    @Test
    void slowServersEndInALoginFailure() {
        body = "{\"access_token\":\"at\",\"token_type\":\"bearer\",\"id\":42,\"sub\":\"g-1\",\"keys\":[]}";
        for (Mode slow : List.of(Mode.HANG, Mode.DRIP_HEADERS, Mode.DRIP)) {
            mode = slow;
            assertStopsInTime(slow + " token", () -> clients.tokens().getTokenResponse(grant(kakao("secret"))),
                    OAuth2AuthorizationException.class);
            assertStopsInTime(slow + " user", () -> clients.users().loadUser(user(kakao("secret"))),
                    OAuth2AuthenticationException.class);
            assertStopsInTime(slow + " oidc user", () -> clients.oidcUsers().loadUser(oidcUser()),
                    OAuth2AuthenticationException.class);
            assertStopsInTime(slow + " certs", () -> clients.idTokens().createDecoder(google())
                    .decode(idToken(newKey(), "client", "https://accounts.google.com", 100)), JwtException.class);
        }
    }

    @Test
    void errorAnswersKeepTheirErrorCode() {
        status = 400;
        body = "{\"error\":\"invalid_grant\",\"error_description\":\"expired\"}";
        assertThatThrownBy(() -> clients.tokens().getTokenResponse(grant(kakao("secret"))))
                .isInstanceOfSatisfying(OAuth2AuthorizationException.class,
                        ex -> assertThat(ex.getError().getErrorCode()).isEqualTo("invalid_grant"));
        assertThatThrownBy(() -> clients.users().loadUser(user(kakao("secret"))))
                .isInstanceOf(OAuth2AuthenticationException.class).hasMessageContaining("invalid_grant");
    }

    /** 200인데 회원 번호가 없는 답입니다. 다른 예외는 로그인 실패 화면이 아니라 500이 됩니다. */
    @Test
    void userInfoWithoutAnIdIsALoginFailure() {
        for (String answer : List.of("", "{}", "null", "[]", "{\"id\":null,\"sub\":null}", "{\"id\":\"\",\"sub\":\"\"}",
                "{\"id\":\" \",\"sub\":\" \"}", "{\"kakao_account\":{},\"name\":\"이름\"}")) {
            body = answer;
            assertThatThrownBy(() -> clients.users().loadUser(user(kakao("secret")))).as(answer)
                    .isInstanceOf(OAuth2AuthenticationException.class);
            assertThatThrownBy(() -> clients.oidcUsers().loadUser(oidcUser())).as(answer)
                    .isInstanceOf(OAuth2AuthenticationException.class);
        }
    }

    private static void assertStopsInTime(String name, ThrowingCallable call, Class<? extends Throwable> failure) {
        long started = System.nanoTime();
        assertThatThrownBy(call).as(name).isInstanceOf(failure);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).as(name).isLessThan(TIMEOUT.plusMillis(1500));
    }

    /** 앞은 기본 클라이언트, 뒤는 우리 클라이언트가 보낸 요청입니다. */
    private void assertSameRequests() {
        assertThat(requests).hasSize(2);
        assertThat(comparable(requests.get(1))).isEqualTo(comparable(requests.get(0)));
        requests.clear();
    }

    /** 헤더 이름의 대소문자와 순서는 뜻이 없으므로 맞춥니다. */
    private static List<String> comparable(String request) {
        String[] parts = request.split("\r\n\r\n", -1);
        String[] lines = parts[0].split("\r\n");
        Set<String> headers = new TreeSet<>();
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            String name = lines[i].substring(0, colon).toLowerCase();
            if (!name.equals("connection") || !lines[i].endsWith("keep-alive")) {
                headers.add(name + lines[i].substring(colon));
            }
        }
        return Stream.of(Stream.of(lines[0]), headers.stream(), Stream.of(parts[1])).flatMap(part -> part).toList();
    }

    // ---- 가짜 서버 ----

    private void answer(Socket socket) {
        try (socket) {
            InputStream in = socket.getInputStream();
            StringBuilder request = new StringBuilder();
            while (request.indexOf("\r\n\r\n") < 0) {
                int next = in.read();
                if (next < 0) {
                    return;
                }
                request.append((char) next);
            }
            var length = Pattern.compile("(?i)content-length: (\\d+)").matcher(request);
            if (length.find()) {
                request.append(new String(in.readNBytes(Integer.parseInt(length.group(1))), StandardCharsets.UTF_8));
            }
            requests.add(request.toString());
            if (mode == Mode.HANG) {
                Thread.sleep(60_000);
            }
            byte[] content = body.getBytes(StandardCharsets.UTF_8);
            String head = "HTTP/1.1 " + status + " X\r\nContent-Type: application/json\r\nContent-Length: "
                    + content.length + "\r\nConnection: close\r\n\r\n";
            OutputStream out = socket.getOutputStream();
            send(out, head.getBytes(StandardCharsets.UTF_8), mode == Mode.DRIP_HEADERS);
            send(out, content, mode == Mode.DRIP);
        } catch (IOException | InterruptedException ex) {
            // 제한 시간이 지나 클라이언트가 끊은 것입니다.
        }
    }

    private static void send(OutputStream out, byte[] bytes, boolean slowly) throws IOException, InterruptedException {
        for (byte value : slowly ? bytes : new byte[0]) {
            out.write(value);
            out.flush();
            Thread.sleep(200);
        }
        if (!slowly) {
            out.write(bytes);
            out.flush();
        }
    }

    // ---- 요청 재료 ----

    private String url(String path) {
        return "http://127.0.0.1:" + server.getLocalPort() + path;
    }

    /** 실제 설정(OAuthProviders)에서 주소만 가짜 서버로 바꿉니다. */
    private ClientRegistration kakao(String secret) {
        return ClientRegistration.withClientRegistration(new OAuthProviders("client", secret, "", "")
                .findByRegistrationId("kakao")).tokenUri(url("/oauth/token")).userInfoUri(url("/v2/user/me")).build();
    }

    private ClientRegistration google() {
        return ClientRegistration.withClientRegistration(new OAuthProviders("", "", "client", "se cret+/")
                .findByRegistrationId("google")).tokenUri(url("/token")).userInfoUri(url("/v3/userinfo"))
                .jwkSetUri(url("/oauth2/v3/certs")).build();
    }

    private OAuth2AuthorizationCodeGrantRequest grant(ClientRegistration registration) {
        String redirect = "http://localhost/login/oauth2/code/" + registration.getRegistrationId();
        var request = OAuth2AuthorizationRequest.authorizationCode().clientId(registration.getClientId())
                .authorizationUri("http://a").redirectUri(redirect).state("s").build();
        return new OAuth2AuthorizationCodeGrantRequest(registration, new OAuth2AuthorizationExchange(request,
                OAuth2AuthorizationResponse.success("co/de+1").redirectUri(redirect).state("s").build()));
    }

    private static OAuth2AccessToken accessToken() {
        return new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "at", Instant.now(),
                Instant.now().plusSeconds(100), Set.of("openid", "profile"));
    }

    private static OAuth2UserRequest user(ClientRegistration registration) {
        return new OAuth2UserRequest(registration, accessToken());
    }

    private OidcUserRequest oidcUser() {
        return new OidcUserRequest(google(), accessToken(), new OidcIdToken("it", Instant.now(),
                Instant.now().plusSeconds(100), Map.of("sub", "g-1")));
    }

    private static String idToken(KeyPair key, String audience, String issuer, int seconds) throws Exception {
        Instant now = Instant.now();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("k").build(),
                new JWTClaimsSet.Builder().subject("g-1").audience(audience).issuer(issuer)
                        .issueTime(Date.from(now.minusSeconds(2000))).expirationTime(Date.from(now.plusSeconds(seconds)))
                        .claim("email_verified", "true").claim("name", "이름").build());
        jwt.sign(new RSASSASigner(key.getPrivate()));
        return jwt.serialize();
    }

    private static KeyPair newKey() throws Exception {
        return KeyPairGenerator.getInstance("RSA").generateKeyPair();
    }

    private static String base64(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
