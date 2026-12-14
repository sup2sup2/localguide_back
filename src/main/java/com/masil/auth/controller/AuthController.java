package com.masil.auth.controller;

import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import com.masil.auth.dto.AccessTokenResponse;
import com.masil.auth.dto.AgreementRequest;
import com.masil.auth.oauth.OAuthProviders;
import com.masil.auth.service.AuthService;
import com.masil.auth.service.SignupService;
import com.masil.auth.support.RefreshTokenCookie;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.global.web.ApiResponse;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {
    private final AuthService sessions;
    private final OAuthProviders providers;
    private final RefreshTokenCookie refreshCookie;
    private final SignupService signups;

    @GetMapping("/providers")
    public ApiResponse<List<String>> providers() {
        return ApiResponse.ok(providers.ids());
    }

    @PostMapping("/refresh")
    public ApiResponse<AccessTokenResponse> refresh(@CookieValue(name = RefreshTokenCookie.NAME, required = false) String cookie,
                   HttpServletRequest request, HttpServletResponse response) {
        requireSameOrigin(request);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        var session = sessions.rotate(cookie);
        refreshCookie.set(response, session.getRefreshToken());
        return ApiResponse.ok(new AccessTokenResponse(session.getUserId(), session.getAccessToken()));
    }

    @PostMapping("/agreements")
    public ApiResponse<AccessTokenResponse> agree(@RequestBody AgreementRequest body,
                  HttpServletRequest request, HttpServletResponse response) {
        requireSameOrigin(request);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        var session = signups.agree(request, body.getTermsAgreed(), body.getPrivacyAgreed());
        if (session.isEmpty()) {
            return ApiResponse.ok(null);
        }
        refreshCookie.set(response, session.get().getRefreshToken());
        return ApiResponse.ok(new AccessTokenResponse(session.get().getUserId(), session.get().getAccessToken()));
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout(@CookieValue(name = RefreshTokenCookie.NAME, required = false) String cookie,
                @RequestHeader(name = "X-Masil-Member", required = false) String expectedMemberId,
                HttpServletRequest request, HttpServletResponse response) {
        requireSameOrigin(request);
        sessions.logout(cookie, expectedMemberId);
        refreshCookie.clear(response);
        return ApiResponse.ok();
    }

    private static void requireSameOrigin(HttpServletRequest request) {
        boolean defaultPort = (request.isSecure() && request.getServerPort() == 443)
                || (!request.isSecure() && request.getServerPort() == 80);
        String origin = UriComponentsBuilder.newInstance().scheme(request.getScheme())
                .host(request.getServerName()).port(defaultPort ? -1 : request.getServerPort()).build().toUriString();
        if (!origin.equals(request.getHeader(HttpHeaders.ORIGIN))) {
            throw new BusinessException(ErrorCode.INVALID_ORIGIN);
        }
    }
}
