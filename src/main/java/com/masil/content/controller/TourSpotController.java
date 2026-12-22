package com.masil.content.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.masil.content.dto.TourSpotDetailResponse;
import com.masil.content.dto.TourSpotGuideResponse;
import com.masil.content.service.TourSpotGuideService;
import com.masil.content.service.TourSpotService;
import com.masil.global.web.ApiResponse;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/tour-spots")
@RequiredArgsConstructor
public class TourSpotController {
    private final TourSpotService tourSpotService;
    private final TourSpotGuideService tourSpotGuideService;

    @GetMapping("/{spotId}")
    public ApiResponse<TourSpotDetailResponse> getDetail(@PathVariable long spotId) {
        return ApiResponse.ok(tourSpotService.getDetail(spotId));
    }

    /** AI를 부를 수 있으므로 회원만 사용합니다. */
    @GetMapping("/{spotId}/guide")
    public ApiResponse<TourSpotGuideResponse> getGuide(@AuthenticationPrincipal Jwt jwt, @PathVariable long spotId) {
        return ApiResponse.ok(tourSpotGuideService.getGuide(Long.parseLong(jwt.getSubject()), spotId));
    }
}
