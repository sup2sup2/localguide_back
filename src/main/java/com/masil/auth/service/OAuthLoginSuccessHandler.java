package com.masil.auth.service;

import java.io.IOException;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import com.masil.auth.support.RefreshTokenCookie;
import com.masil.auth.support.SignupSession;
import com.masil.global.web.Redirects;
import com.masil.user.service.UserService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
@RequiredArgsConstructor
public class OAuthLoginSuccessHandler implements AuthenticationSuccessHandler {
    private final UserService users;
    private final AuthService sessions;
    private final RefreshTokenCookie refreshCookie;
    private final SignupSession signupSession;

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication auth) throws IOException {
        try {
            OAuth2AuthenticationToken oauth = (OAuth2AuthenticationToken) auth;
            String provider = oauth.getAuthorizedClientRegistrationId();
            String providerUserId = oauth.getPrincipal().getName();
            var user = users.findBySocial(provider, providerUserId);
            if (user.isPresent()) {
                // The OAuth login session (state, authorized client) is no longer needed.
                signupSession.discard(request);
                refreshCookie.set(response, sessions.start(user.get().getUserId()));
                Redirects.seeOther(response, "/?login=success");
                return;
            }
            // New users get no user row or service token until they agree; the session holds only the pending data.
            signupSession.start(request, provider, providerUserId,
                    profileName(provider, oauth.getPrincipal().getAttributes()));
            Redirects.seeOther(response, "/signup/agreements");
        } catch (RuntimeException ex) {
            log.warn("Social sign-in did not finish ({})", ex.getClass().getSimpleName());
            signupSession.discard(request);
            Redirects.seeOther(response, "/login?error=oauth");
        }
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
