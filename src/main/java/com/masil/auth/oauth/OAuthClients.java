package com.masil.auth.oauth;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenDecoderFactory;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenValidator;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoderFactory;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestTemplate;

/**
 * 소셜 로그인 서버에 토큰, 회원 정보, 서명 키를 묻는 클라이언트입니다. Spring Security의 기본 클라이언트에는 제한 시간이 없어,
 * 로그인 서버가 답하지 않으면 요청 스레드가 쌓여 API 전체가 멈춥니다. 제한 시간만 더하고 보내는 요청과 오류 처리는 기본과 같게 둡니다.
 * 제한 시간은 답을 끝까지 받는 시간이라, 조금씩 흘려보내는 답도 끊습니다.
 */
@Component
public class OAuthClients {
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(5);

    private static final OAuth2Error INVALID_USER_INFO = new OAuth2Error("invalid_user_info_response");

    private final Duration readTimeout;

    public OAuthClients() {
        this(READ_TIMEOUT);
    }

    OAuthClients(Duration readTimeout) {
        this.readTimeout = readTimeout;
    }

    public OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> tokens() {
        var client = new RestClientAuthorizationCodeTokenResponseClient();
        client.setRestClient(RestClient.builder()
                .requestFactory(requestFactory(HttpClient.newBuilder()))
                .configureMessageConverters(converters -> converters
                        .addCustomConverter(new FormHttpMessageConverter())
                        .addCustomConverter(new OAuth2AccessTokenResponseHttpMessageConverter()))
                .defaultStatusHandler(new OAuth2ErrorResponseErrorHandler()).build());
        return client;
    }

    public OAuth2UserService<OAuth2UserRequest, OAuth2User> users() {
        return checked(userInfo());
    }

    public OAuth2UserService<OidcUserRequest, OidcUser> oidcUsers() {
        OidcUserService service = new OidcUserService();
        service.setOauth2UserService(userInfo());
        return checked(service);
    }

    /** OidcIdTokenDecoderFactory에는 HTTP 클라이언트를 바꾸는 방법이 없어, 같은 검증을 하는 디코더를 직접 만듭니다. */
    public JwtDecoderFactory<ClientRegistration> idTokens() {
        RestTemplate http = restTemplate();
        return registration -> {
            NimbusJwtDecoder decoder = NimbusJwtDecoder
                    .withJwkSetUri(registration.getProviderDetails().getJwkSetUri())
                    .jwsAlgorithm(SignatureAlgorithm.RS256).restOperations(http).build();
            decoder.setJwtValidator(JwtValidators.createDefaultWithValidators(new OidcIdTokenValidator(registration)));
            decoder.setClaimSetConverter(OidcIdTokenDecoderFactory.createDefaultClaimTypeConverter());
            return decoder;
        };
    }

    private DefaultOAuth2UserService userInfo() {
        RestTemplate http = restTemplate();
        http.setErrorHandler(new OAuth2ErrorResponseErrorHandler());
        DefaultOAuth2UserService service = new DefaultOAuth2UserService();
        service.setRestOperations(http);
        return service;
    }

    /**
     * 기본 클라이언트는 HttpURLConnection을 쓰는데, 읽기 제한이 한 번 읽을 때마다 새로 시작돼 전체 시간을 막지 못합니다.
     * 그래서 JDK HttpClient로 바꾸고, HTTP 버전, 다른 주소로 따라가기, 압축, User-Agent는 HttpURLConnection과 맞춥니다.
     */
    private RestTemplate restTemplate() {
        JdkClientHttpRequestFactory factory = requestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1).followRedirects(HttpClient.Redirect.NORMAL));
        factory.enableCompression(false);
        RestTemplate http = new RestTemplate(factory);
        http.getInterceptors().add((request, body, execution) -> {
            request.getHeaders().set(HttpHeaders.USER_AGENT, "Java/" + System.getProperty("java.version"));
            return execution.execute(request, body);
        });
        return http;
    }

    private JdkClientHttpRequestFactory requestFactory(HttpClient.Builder http) {
        var factory = new JdkClientHttpRequestFactory(http.connectTimeout(CONNECT_TIMEOUT).build());
        factory.setReadTimeout(readTimeout);
        return factory;
    }

    /** 200으로 온 회원 정보가 비었거나 회원 번호가 없으면 Spring Security가 500이 되는 예외를 던지므로, 로그인 실패로 바꿉니다. */
    private static <R extends OAuth2UserRequest, U extends OAuth2User> OAuth2UserService<R, U> checked(
            OAuth2UserService<R, U> service) {
        return request -> {
            try {
                U user = service.loadUser(request);
                if (!user.getName().isBlank()) {
                    return user;
                }
            } catch (IllegalArgumentException ex) {
                throw new OAuth2AuthenticationException(INVALID_USER_INFO, ex);
            }
            throw new OAuth2AuthenticationException(INVALID_USER_INFO);
        };
    }
}
