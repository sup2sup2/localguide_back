package com.masil.localpost.controller;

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

import com.masil.global.dao.DeadlockRetry;
import com.masil.global.web.ApiResponse;
import com.masil.localpost.dto.LikeResponse;
import com.masil.localpost.dto.LocalPostIdResponse;
import com.masil.localpost.dto.LocalPostRequest;
import com.masil.localpost.dto.LocalPostResponse;
import com.masil.localpost.service.LikeService;
import com.masil.localpost.service.LocalPostService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/local-posts")
@RequiredArgsConstructor
public class LocalPostController {
    private final LocalPostService localPostService;
    private final LikeService likeService;

    /** 유효한 현지인 인증이 있는 회원이 인증한 지역에만 쓸 수 있습니다. */
    @PostMapping
    public ApiResponse<LocalPostIdResponse> create(@AuthenticationPrincipal Jwt jwt,
                                                   @RequestBody LocalPostRequest request) {
        return ApiResponse.ok(localPostService.create(userId(jwt), request));
    }

    /** 비회원도 호출할 수 있습니다. 숨김 글은 작성자가 아니면 404입니다. */
    @GetMapping("/{postId}")
    public ApiResponse<LocalPostResponse> get(@AuthenticationPrincipal Jwt jwt, @PathVariable long postId) {
        return ApiResponse.ok(localPostService.get(jwt == null ? null : userId(jwt), postId));
    }

    @PutMapping("/{postId}")
    public ApiResponse<LocalPostResponse> update(@AuthenticationPrincipal Jwt jwt, @PathVariable long postId,
                                                 @RequestBody LocalPostRequest request) {
        return ApiResponse.ok(localPostService.update(userId(jwt), postId, request));
    }

    @DeleteMapping("/{postId}")
    public ApiResponse<Void> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable long postId) {
        localPostService.delete(userId(jwt), postId);
        return ApiResponse.ok();
    }

    /** 부를 때마다 좋아요를 누르거나 취소합니다. */
    @PostMapping("/{postId}/likes")
    public ApiResponse<LikeResponse> toggleLike(@AuthenticationPrincipal Jwt jwt, @PathVariable long postId) {
        return ApiResponse.ok(DeadlockRetry.run("Like", () -> likeService.toggle(userId(jwt), postId)));
    }

    private static long userId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
