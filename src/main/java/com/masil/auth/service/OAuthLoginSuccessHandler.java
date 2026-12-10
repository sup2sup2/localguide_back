package com.masil.auth.service;

import java.io.IOException;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import com.masil.auth.controller.AuthController;
import com.masil.member.service.MemberService;

@Component
public class OAuthLoginSuccessHandler implements AuthenticationSuccessHandler {
    private static final Logger LOG = LoggerFactory.getLogger(OAuthLoginSuccessHandler.class);

    private final MemberService members;
    private final AuthService sessions;

    public OAuthLoginSuccessHandler(MemberService members, AuthService sessions) {
        this.members = members;
        this.sessions = sessions;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication auth) throws IOException {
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
    }

    public static void redirect(HttpServletResponse response, String location) {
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
