package com.masil.auth.controller;

import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

import com.masil.auth.dto.AccessTokenResponse;
import com.masil.auth.oauth.OAuthProviders;
import com.masil.auth.service.AuthService;
import com.masil.auth.support.RefreshTokenCookie;

@RestController
public class AuthController {
    private final AuthService sessions;
    private final OAuthProviders providers;
    private final RefreshTokenCookie refreshCookie;

    AuthController(AuthService sessions, OAuthProviders providers, RefreshTokenCookie refreshCookie) {
        this.sessions = sessions;
        this.providers = providers;
        this.refreshCookie = refreshCookie;
    }

    @GetMapping("/api/auth/providers")
    List<String> providers() {
        return providers.ids();
    }

    @PostMapping("/api/auth/refresh")
    AccessTokenResponse refresh(@CookieValue(name = RefreshTokenCookie.NAME, required = false) String cookie,
                   HttpServletRequest request, HttpServletResponse response) {
        requireSameOrigin(request);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        var session = sessions.rotate(cookie);
        refreshCookie.set(response, session.refreshToken());
        return new AccessTokenResponse(session.memberId(), session.accessToken());
    }

    @PostMapping("/api/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@CookieValue(name = RefreshTokenCookie.NAME, required = false) String cookie,
                @RequestHeader(name = "X-Masil-Member", required = false) String expectedMemberId,
                HttpServletRequest request, HttpServletResponse response) {
        requireSameOrigin(request);
        sessions.logout(cookie, expectedMemberId);
        refreshCookie.clear(response);
    }

    private static void requireSameOrigin(HttpServletRequest request) {
        boolean defaultPort = (request.isSecure() && request.getServerPort() == 443)
                || (!request.isSecure() && request.getServerPort() == 80);
        String origin = UriComponentsBuilder.newInstance().scheme(request.getScheme())
                .host(request.getServerName()).port(defaultPort ? -1 : request.getServerPort()).build().toUriString();
        if (!origin.equals(request.getHeader(HttpHeaders.ORIGIN))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }
}
