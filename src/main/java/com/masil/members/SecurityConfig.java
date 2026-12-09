package com.masil.members;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.NullSecurityContextRepository;

@Configuration(proxyBeanMethods = false)
class SecurityConfig {
    private static final Logger LOG = LoggerFactory.getLogger(SecurityConfig.class);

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
    SecurityFilterChain apiSecurity(HttpSecurity http, JwtTokens tokens, MemberStore members) throws Exception {
        return http.securityMatcher("/api/**")
                // Access uses bearer headers. Cookie endpoints verify the request Origin separately.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, "/api/health", "/api/health/**", "/api/contents",
                                "/api/regions", "/api/places/*", "/api/auth/providers").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/refresh", "/api/auth/logout").permitAll()
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .anyRequest().hasAnyRole("USER", "ADMIN"))
                .oauth2ResourceServer(resource -> resource.jwt(jwt -> jwt.decoder(tokens.decoder("access"))
                        .jwtAuthenticationConverter(token -> {
                            long id;
                            try {
                                id = Long.parseLong(token.getSubject());
                            } catch (NumberFormatException ex) {
                                throw new OAuth2AuthenticationException(new OAuth2Error("invalid_token"));
                            }
                            var member = members.find(id).orElseThrow(() ->
                                    new OAuth2AuthenticationException(new OAuth2Error("invalid_token")));
                            return new JwtAuthenticationToken(token,
                                    List.of(new SimpleGrantedAuthority("ROLE_" + member.role())));
                        })))
                .build();
    }

    @Bean
    SecurityFilterChain loginSecurity(HttpSecurity http, OAuthProviders providers,
                                      MemberService members, SessionService sessions) throws Exception {
        http.securityContext(context -> context.securityContextRepository(new NullSecurityContextRepository()))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers("/oauth2/authorization/*", "/login/oauth2/code/*", "/error").permitAll()
                        .anyRequest().denyAll());
        if (!providers.ids().isEmpty()) {
            http.oauth2Login(login -> login.loginPage("/login").clientRegistrationRepository(providers)
                    .authorizedClientRepository(new HttpSessionOAuth2AuthorizedClientRepository())
                    .failureHandler((request, response, failure) -> redirect(response, "/login?error=oauth"))
                    .successHandler((request, response, auth) -> {
                        try {
                            OAuth2AuthenticationToken oauth = (OAuth2AuthenticationToken) auth;
                            String provider = oauth.getAuthorizedClientRegistrationId();
                            var member = members.signIn(provider, oauth.getPrincipal().getName(),
                                    profileName(provider, oauth.getPrincipal().getAttributes()));
                            AuthController.setRefreshCookie(response, sessions.start(member.id()));
                            redirect(response, "/?login=success");
                        } catch (RuntimeException ex) {
                            LOG.warn("Social sign-in did not finish ({})", ex.getClass().getSimpleName());
                            redirect(response, "/login?error=oauth");
                        } finally {
                            var session = request.getSession(false);
                            if (session != null) {
                                session.invalidate();
                            }
                        }
                    }));
        }
        return http.build();
    }

    private static void redirect(HttpServletResponse response, String location) {
        response.setStatus(HttpServletResponse.SC_SEE_OTHER);
        response.setHeader("Location", location);
        response.setHeader("Cache-Control", "no-store");
    }

    private static String profileName(String provider, Map<String, Object> attributes) {
        if ("kakao".equals(provider)) {
            if (attributes.get("kakao_account") instanceof Map<?, ?> account
                    && account.get("profile") instanceof Map<?, ?> profile
                    && profile.get("nickname") instanceof String nickname) {
                return nickname;
            }
            return null;
        }
        return attributes.get("name") instanceof String name ? name : null;
    }
}
