package com.masil.members;

import java.time.Duration;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

@RestController
class AuthController {
    private static final String REFRESH_COOKIE = "masil_refresh";
    private final SessionService sessions;
    private final OAuthProviders providers;

    AuthController(SessionService sessions, OAuthProviders providers) {
        this.sessions = sessions;
        this.providers = providers;
    }

    @GetMapping("/api/auth/providers")
    List<String> providers() {
        return providers.ids();
    }

    @PostMapping("/api/auth/refresh")
    Access refresh(@CookieValue(name = REFRESH_COOKIE, required = false) String cookie,
                   HttpServletRequest request, HttpServletResponse response) {
        requireSameOrigin(request);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        var session = sessions.rotate(cookie);
        setRefreshCookie(response, session.refreshToken());
        return new Access(session.memberId(), session.accessToken());
    }

    @PostMapping("/api/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@CookieValue(name = REFRESH_COOKIE, required = false) String cookie,
                @RequestHeader(name = "X-Masil-Member", required = false) String expectedMemberId,
                HttpServletRequest request, HttpServletResponse response) {
        requireSameOrigin(request);
        sessions.logout(cookie, expectedMemberId);
        clearRefreshCookie(response);
    }

    static void setRefreshCookie(HttpServletResponse response, String token) {
        writeRefreshCookie(response, token, JwtTokens.REFRESH_TTL);
    }

    static void clearRefreshCookie(HttpServletResponse response) {
        writeRefreshCookie(response, "", Duration.ZERO);
    }

    private static void writeRefreshCookie(HttpServletResponse response, String token, Duration ttl) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(REFRESH_COOKIE, token)
                .path("/api/auth").httpOnly(true).secure(true).sameSite("Lax").maxAge(ttl).build().toString());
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

    record Access(String memberId, String accessToken) {}
}
