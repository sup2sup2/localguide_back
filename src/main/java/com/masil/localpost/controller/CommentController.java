package com.masil.localpost.controller;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.masil.global.dao.DeadlockRetry;
import com.masil.global.web.ApiResponse;
import com.masil.localpost.dto.CommentIdResponse;
import com.masil.localpost.dto.CommentRequest;
import com.masil.localpost.dto.CommentResponse;
import com.masil.localpost.service.CommentService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class CommentController {
    private final CommentService commentService;

    /** 비회원도 호출할 수 있습니다. */
    @GetMapping("/local-posts/{postId}/comments")
    public ApiResponse<List<CommentResponse>> getComments(@AuthenticationPrincipal Jwt jwt,
                                                          @PathVariable long postId) {
        return ApiResponse.ok(commentService.getComments(jwt == null ? null : userId(jwt), postId));
    }

    @PostMapping("/local-posts/{postId}/comments")
    public ApiResponse<CommentIdResponse> create(@AuthenticationPrincipal Jwt jwt, @PathVariable long postId,
                                                 @RequestBody CommentRequest request) {
        return ApiResponse.ok(DeadlockRetry.run("Comment",
                () -> commentService.create(userId(jwt), postId, request)));
    }

    @DeleteMapping("/comments/{commentId}")
    public ApiResponse<Void> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable long commentId) {
        commentService.delete(userId(jwt), commentId);
        return ApiResponse.ok();
    }

    private static long userId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
