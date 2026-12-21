package com.masil.guide.controller;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.masil.global.web.ApiResponse;
import com.masil.guide.dto.GuideApplicationRequest;
import com.masil.guide.dto.GuideApplicationResponse;
import com.masil.guide.dto.GuideRecruitIdResponse;
import com.masil.guide.dto.GuideRecruitPageResponse;
import com.masil.guide.dto.GuideRecruitRequest;
import com.masil.guide.dto.GuideRecruitResponse;
import com.masil.guide.dto.GuideRecruitSearchCondition;
import com.masil.guide.service.GuideApplicationService;
import com.masil.guide.service.GuideRecruitService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/guide-recruits")
@RequiredArgsConstructor
public class GuideRecruitController {
    private final GuideRecruitService recruitService;
    private final GuideApplicationService applicationService;

    /** 비회원도 호출할 수 있습니다. regionCode는 시/도(2자리)나 시/군/구(5자리)입니다. */
    @GetMapping
    public ApiResponse<GuideRecruitPageResponse> getRecruits(@RequestParam(required = false) String regionCode,
                                                             @RequestParam(required = false) String status,
                                                             @RequestParam(defaultValue = "1") int page,
                                                             @RequestParam(defaultValue = "12") int size) {
        return ApiResponse.ok(recruitService.getRecruits(
                GuideRecruitSearchCondition.of(regionCode, status, page, size)));
    }

    /** 비회원도 호출할 수 있습니다. 숨김 글은 작성자가 아니면 404입니다. */
    @GetMapping("/{recruitId}")
    public ApiResponse<GuideRecruitResponse> get(@AuthenticationPrincipal Jwt jwt, @PathVariable long recruitId) {
        return ApiResponse.ok(recruitService.get(jwt == null ? null : userId(jwt), recruitId));
    }

    /** 유효한 현지인 인증이 있는 회원이 인증한 지역에만 쓸 수 있습니다. */
    @PostMapping
    public ApiResponse<GuideRecruitIdResponse> create(@AuthenticationPrincipal Jwt jwt,
                                                      @RequestBody GuideRecruitRequest request) {
        return ApiResponse.ok(recruitService.create(userId(jwt), request));
    }

    @PutMapping("/{recruitId}")
    public ApiResponse<GuideRecruitResponse> update(@AuthenticationPrincipal Jwt jwt, @PathVariable long recruitId,
                                                    @RequestBody GuideRecruitRequest request) {
        return ApiResponse.ok(recruitService.update(userId(jwt), recruitId, request));
    }

    @PatchMapping("/{recruitId}/close")
    public ApiResponse<GuideRecruitResponse> close(@AuthenticationPrincipal Jwt jwt, @PathVariable long recruitId) {
        return ApiResponse.ok(recruitService.close(userId(jwt), recruitId));
    }

    @PatchMapping("/{recruitId}/cancel")
    public ApiResponse<GuideRecruitResponse> cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable long recruitId) {
        return ApiResponse.ok(recruitService.cancel(userId(jwt), recruitId));
    }

    /** 신청 한마디가 없으면 본문을 보내지 않아도 됩니다. */
    @PostMapping("/{recruitId}/applications")
    public ApiResponse<GuideApplicationResponse> apply(@AuthenticationPrincipal Jwt jwt, @PathVariable long recruitId,
                                                       @RequestBody(required = false) GuideApplicationRequest request) {
        return ApiResponse.ok(applicationService.apply(userId(jwt), recruitId, request));
    }

    @DeleteMapping("/{recruitId}/applications/me")
    public ApiResponse<Void> cancelMyApplication(@AuthenticationPrincipal Jwt jwt, @PathVariable long recruitId) {
        applicationService.cancelMine(userId(jwt), recruitId);
        return ApiResponse.ok();
    }

    @GetMapping("/{recruitId}/applications")
    public ApiResponse<List<GuideApplicationResponse>> getApplications(@AuthenticationPrincipal Jwt jwt,
                                                                       @PathVariable long recruitId) {
        return ApiResponse.ok(applicationService.getApplications(userId(jwt), recruitId));
    }

    private static long userId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
