package com.masil.global.config;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.jwt.JwtDecoderFactory;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.NullSecurityContextRepository;

import com.masil.auth.oauth.OAuthClients;
import com.masil.auth.oauth.OAuthProviders;
import com.masil.auth.service.OAuthLoginSuccessHandler;
import com.masil.global.exception.ErrorCode;
import com.masil.global.exception.ErrorResponseWriter;
import com.masil.global.security.JwtTokens;
import com.masil.global.web.Redirects;
import com.masil.user.dao.UserDao;

import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
class SecurityConfig {
    @Bean
    JwtTokens jwtTokens(@Value("${masil.auth.jwt-secret}") String secret, OAuthProviders providers) {
        if (!secret.isBlank()) {
            return new JwtTokens(secret);
        }
        if (!providers.ids().isEmpty()) {
            throw new IllegalStateException("MASIL_JWT_SECRET is required when social login is enabled.");
        }
        byte[] ephemeral = new byte[32];
        new SecureRandom().nextBytes(ephemeral);
        return new JwtTokens(Base64.getEncoder().encodeToString(ephemeral));
    }

    @Bean
    @Order(1)
    SecurityFilterChain apiSecurity(HttpSecurity http, JwtTokens tokens, UserDao users, ObjectMapper json)
            throws Exception {
        // Bearer handlers keep the WWW-Authenticate header semantics; the JSON body is written on top of them.
        var bearerEntryPoint = new BearerTokenAuthenticationEntryPoint();
        var bearerDenied = new BearerTokenAccessDeniedHandler();
        AuthenticationEntryPoint entryPoint = (request, response, ex) -> {
            bearerEntryPoint.commence(request, response, ex);
            ErrorResponseWriter.write(response, json, ErrorCode.UNAUTHORIZED);
        };
        AccessDeniedHandler denied = (request, response, ex) -> {
            bearerDenied.handle(request, response, ex);
            ErrorResponseWriter.write(response, json, ErrorCode.FORBIDDEN);
        };
        return http.securityMatcher("/api/**")
                // Access uses bearer headers. Cookie endpoints verify the request Origin separately.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, "/api/health", "/api/health/**", "/api/v1/contents",
                                "/api/v1/tour-spots/*", "/api/v1/regions/sido", "/api/v1/regions/sigungu",
                                "/api/v1/auth/providers", "/api/v1/courses/*", "/api/v1/files/*/download",
                                "/api/v1/local-posts/*", "/api/v1/local-posts/*/comments",
                                "/api/v1/guide-recruits", "/api/v1/guide-recruits/*").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/refresh", "/api/v1/auth/logout",
                                "/api/v1/auth/agreements").permitAll()
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .anyRequest().hasAnyRole("USER", "ADMIN"))
                .exceptionHandling(handling -> handling.authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(denied))
                .oauth2ResourceServer(resource -> resource.authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(denied).jwt(jwt -> jwt.decoder(tokens.decoder("access"))
                        .jwtAuthenticationConverter(token -> {
                            long id;
                            try {
                                id = Long.parseLong(token.getSubject());
                            } catch (NumberFormatException ex) {
                                throw new OAuth2AuthenticationException(new OAuth2Error("invalid_token"));
                            }
                            var user = users.findById(id).orElseThrow(() ->
                                    new OAuth2AuthenticationException(new OAuth2Error("invalid_token")));
                            return new JwtAuthenticationToken(token,
                                    List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole())));
                        })))
                .build();
    }

    /** 구글 로그인의 ID 토큰을 확인합니다. oauth2Login은 이 빈이 있으면 기본 디코더 대신 씁니다. */
    @Bean
    JwtDecoderFactory<ClientRegistration> idTokenDecoderFactory(OAuthClients clients) {
        return clients.idTokens();
    }

    @Bean
    SecurityFilterChain loginSecurity(HttpSecurity http, OAuthProviders providers, OAuthClients clients,
                                      OAuthLoginSuccessHandler successHandler) throws Exception {
        http.securityContext(context -> context.securityContextRepository(new NullSecurityContextRepository()))
                .authorizeHttpRequests(requests -> requests
                        // The STOMP handshake is public; the CONNECT frame carries the bearer token (chat STOMP interceptor).
                        .requestMatchers("/oauth2/authorization/*", "/login/oauth2/code/*", "/error",
                                "/ws-stomp").permitAll()
                        .anyRequest().denyAll());
        if (!providers.ids().isEmpty()) {
            http.oauth2Login(login -> login.loginPage("/login").clientRegistrationRepository(providers)
                    .authorizedClientRepository(new HttpSessionOAuth2AuthorizedClientRepository())
                    .tokenEndpoint(token -> token.accessTokenResponseClient(clients.tokens()))
                    .userInfoEndpoint(user -> user.userService(clients.users()).oidcUserService(clients.oidcUsers()))
                    .failureHandler((request, response, failure) -> Redirects.seeOther(response, "/login?error=oauth"))
                    .successHandler(successHandler));
        }
        return http.build();
    }
}
