package com.masil.course.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.masil.course.dto.CourseIdResponse;
import com.masil.course.dto.CourseRequest;
import com.masil.course.dto.CourseResponse;
import com.masil.course.service.CourseService;
import com.masil.global.web.ApiResponse;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/courses")
@RequiredArgsConstructor
public class CourseController {
    private final CourseService courseService;

    @PostMapping
    public ApiResponse<CourseIdResponse> create(@AuthenticationPrincipal Jwt jwt, @RequestBody CourseRequest request) {
        return ApiResponse.ok(courseService.create(userId(jwt), request));
    }

    /** 비회원도 호출할 수 있습니다. 공개 연결이 없는 남의 코스는 404입니다. */
    @GetMapping("/{courseId}")
    public ApiResponse<CourseResponse> get(@AuthenticationPrincipal Jwt jwt, @PathVariable long courseId) {
        return ApiResponse.ok(courseService.get(jwt == null ? null : userId(jwt), courseId));
    }

    @PutMapping("/{courseId}")
    public ApiResponse<CourseResponse> update(@AuthenticationPrincipal Jwt jwt, @PathVariable long courseId,
                                              @RequestBody CourseRequest request) {
        return ApiResponse.ok(courseService.update(userId(jwt), courseId, request));
    }

    @DeleteMapping("/{courseId}")
    public ApiResponse<Void> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable long courseId) {
        courseService.delete(userId(jwt), courseId);
        return ApiResponse.ok();
    }

    private static long userId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
