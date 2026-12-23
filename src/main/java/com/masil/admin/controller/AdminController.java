package com.masil.admin.controller;

import java.time.LocalDateTime;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.masil.admin.dto.AdminHiddenContentResponse;
import com.masil.admin.dto.AdminHideRequest;
import com.masil.admin.dto.AdminHideResponse;
import com.masil.admin.dto.AdminPageRequest;
import com.masil.admin.dto.AdminPageResponse;
import com.masil.admin.dto.AdminUserResponse;
import com.masil.admin.dto.AdminUserSearchCondition;
import com.masil.admin.dto.TourSyncLogResponse;
import com.masil.admin.dto.TourSyncRunResponse;
import com.masil.admin.service.AdminContentService;
import com.masil.admin.service.AdminTourSyncService;
import com.masil.admin.service.AdminUserService;
import com.masil.global.web.ApiResponse;

import lombok.RequiredArgsConstructor;

/** 관리자 대시보드(F901)입니다. 경로 전체가 ADMIN 전용입니다(SecurityConfig). */
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminController {
    private final AdminUserService userService;
    private final AdminContentService contentService;
    private final AdminTourSyncService tourSyncService;

    /** nickname은 부분 일치, verificationStatus는 NONE·VERIFIED·EXPIRED입니다. */
    @GetMapping("/users")
    public ApiResponse<AdminPageResponse<AdminUserResponse>> getUsers(
            @RequestParam(required = false) String nickname,
            @RequestParam(required = false) String verificationStatus,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "12") int size) {
        return ApiResponse.ok(userService.getUsers(
                AdminUserSearchCondition.of(nickname, verificationStatus, page, size, LocalDateTime.now())));
    }

    @DeleteMapping("/users/{userId}")
    public ApiResponse<Void> withdraw(@AuthenticationPrincipal Jwt jwt, @PathVariable long userId) {
        userService.withdraw(adminId(jwt), userId);
        return ApiResponse.ok();
    }

    @DeleteMapping("/users/{userId}/local-verification")
    public ApiResponse<Void> revokeVerification(@AuthenticationPrincipal Jwt jwt, @PathVariable long userId) {
        userService.revokeVerification(adminId(jwt), userId);
        return ApiResponse.ok();
    }

    /** 숨긴 콘텐츠 목록입니다. contentType은 post, recruit, comment입니다. */
    @GetMapping("/contents/{contentType}/hidden")
    public ApiResponse<AdminPageResponse<AdminHiddenContentResponse>> getHidden(
            @PathVariable String contentType,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "12") int size) {
        return ApiResponse.ok(contentService.getHidden(contentType, AdminPageRequest.of(page, size)));
    }

    /** 본문의 hidden 상태로 맞춥니다. contentType은 post, recruit, comment입니다. */
    @PatchMapping("/contents/{contentType}/{id}/hide")
    public ApiResponse<AdminHideResponse> setHidden(@AuthenticationPrincipal Jwt jwt,
                                                    @PathVariable String contentType, @PathVariable long id,
                                                    @RequestBody AdminHideRequest request) {
        return ApiResponse.ok(contentService.setHidden(adminId(jwt), contentType, id, request.getHidden()));
    }

    @DeleteMapping("/contents/{contentType}/{id}")
    public ApiResponse<Void> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable String contentType,
                                    @PathVariable long id) {
        contentService.delete(adminId(jwt), contentType, id);
        return ApiResponse.ok();
    }

    @GetMapping("/tour-sync/logs")
    public ApiResponse<AdminPageResponse<TourSyncLogResponse>> getTourSyncLogs(
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "12") int size) {
        return ApiResponse.ok(tourSyncService.getLogs(AdminPageRequest.of(page, size)));
    }

    /** 끝날 때까지 기다립니다. */
    @PostMapping("/tour-sync/run")
    public ApiResponse<TourSyncRunResponse> runTourSync(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(tourSyncService.run(adminId(jwt)));
    }

    private static long adminId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
