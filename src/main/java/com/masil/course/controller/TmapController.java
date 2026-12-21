package com.masil.course.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.masil.course.dto.TmapPlacePageResponse;
import com.masil.course.service.CourseRouteService;
import com.masil.global.web.ApiResponse;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/tmap")
@RequiredArgsConstructor
public class TmapController {
    private final CourseRouteService courseRouteService;

    @GetMapping("/places")
    public ApiResponse<TmapPlacePageResponse> searchPlaces(@RequestParam String keyword,
                                                           @RequestParam(defaultValue = "1") int page) {
        return ApiResponse.ok(courseRouteService.searchPlaces(keyword, page));
    }
}
