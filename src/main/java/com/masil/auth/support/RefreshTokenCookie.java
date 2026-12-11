package com.masil.auth.support;

import java.time.Duration;

import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import com.masil.global.security.JwtTokens;

@Component
public class RefreshTokenCookie {
    public static final String NAME = "masil_refresh";

    public void set(HttpServletResponse response, String token) {
        write(response, token, JwtTokens.REFRESH_TTL);
    }

    public void clear(HttpServletResponse response) {
        write(response, "", Duration.ZERO);
    }

    private static void write(HttpServletResponse response, String token, Duration ttl) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(NAME, token)
                .path("/api/v1/auth").httpOnly(true).secure(true).sameSite("Lax").maxAge(ttl).build().toString());
    }
}
