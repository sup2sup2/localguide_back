package com.masil.content.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.masil.content.dto.TourSpotDetailResponse;
import com.masil.content.service.TourSpotService;
import com.masil.global.web.ApiResponse;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/tour-spots")
@RequiredArgsConstructor
public class TourSpotController {
    private final TourSpotService tourSpotService;

    @GetMapping("/{spotId}")
    public ApiResponse<TourSpotDetailResponse> getDetail(@PathVariable long spotId) {
        return ApiResponse.ok(tourSpotService.getDetail(spotId));
    }
}
