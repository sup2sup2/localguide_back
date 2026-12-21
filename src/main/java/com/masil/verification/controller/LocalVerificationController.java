package com.masil.verification.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.masil.global.web.ApiResponse;
import com.masil.verification.dto.LocalVerificationRequest;
import com.masil.verification.dto.LocalVerificationResponse;
import com.masil.verification.service.LocalVerificationService;

import lombok.RequiredArgsConstructor;

/** 현지인 동네 인증(F301)입니다. 회원만 호출할 수 있습니다(SecurityConfig의 /api/** 기본 규칙). */
@RestController
@RequestMapping("/api/v1/local-verifications")
@RequiredArgsConstructor
public class LocalVerificationController {
    private final LocalVerificationService verificationService;

    @GetMapping("/me")
    public ApiResponse<LocalVerificationResponse> me(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(verificationService.getMine(userId(jwt)));
    }

    /** 요청 값 검증은 서비스에서 합니다(실패 시 400 INVALID_REQUEST). */
    @PostMapping
    public ApiResponse<LocalVerificationResponse> verify(@AuthenticationPrincipal Jwt jwt,
                                                         @RequestBody LocalVerificationRequest request) {
        return ApiResponse.ok(verificationService.verify(userId(jwt), request));
    }

    private static long userId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
