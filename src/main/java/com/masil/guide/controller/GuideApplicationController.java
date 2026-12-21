package com.masil.guide.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.masil.global.web.ApiResponse;
import com.masil.guide.dto.GuideApplicationResponse;
import com.masil.guide.service.GuideApplicationService;

import lombok.RequiredArgsConstructor;

/** 모집 글 작성자가 참여 신청을 승인·거절합니다. */
@RestController
@RequestMapping("/api/v1/guide-applications")
@RequiredArgsConstructor
public class GuideApplicationController {
    private final GuideApplicationService applicationService;

    @PatchMapping("/{applicationId}/approve")
    public ApiResponse<GuideApplicationResponse> approve(@AuthenticationPrincipal Jwt jwt,
                                                         @PathVariable long applicationId) {
        return ApiResponse.ok(applicationService.approve(userId(jwt), applicationId));
    }

    @PatchMapping("/{applicationId}/reject")
    public ApiResponse<GuideApplicationResponse> reject(@AuthenticationPrincipal Jwt jwt,
                                                        @PathVariable long applicationId) {
        return ApiResponse.ok(applicationService.reject(userId(jwt), applicationId));
    }

    private static long userId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
