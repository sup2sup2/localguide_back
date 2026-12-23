package com.masil.chat.controller;

import java.util.List;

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

import com.masil.chat.dto.ChatDirectRoomRequest;
import com.masil.chat.dto.ChatMessagePageResponse;
import com.masil.chat.dto.ChatReadRequest;
import com.masil.chat.dto.ChatRoomResponse;
import com.masil.chat.dto.ChatSummaryResponse;
import com.masil.chat.dto.ChatSummaryUsageResponse;
import com.masil.chat.service.ChatRoomService;
import com.masil.chat.service.ChatSummaryService;
import com.masil.global.dao.DeadlockRetry;
import com.masil.global.web.ApiResponse;

import lombok.RequiredArgsConstructor;

/** 채팅방 REST API(F701)입니다. 회원만 호출할 수 있습니다(SecurityConfig의 /api/** 기본 규칙). */
@RestController
@RequestMapping("/api/v1/chat/rooms")
@RequiredArgsConstructor
public class ChatRoomController {
    private final ChatRoomService chatRoomService;
    private final ChatSummaryService chatSummaryService;

    @GetMapping
    public ApiResponse<List<ChatRoomResponse>> myRooms(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(chatRoomService.getMyRooms(userId(jwt)));
    }

    @PostMapping("/direct")
    public ApiResponse<ChatRoomResponse> openDirect(@AuthenticationPrincipal Jwt jwt,
                                                    @RequestBody ChatDirectRoomRequest request) {
        return ApiResponse.ok(DeadlockRetry.run("Direct chat room",
                () -> chatRoomService.openDirectRoom(userId(jwt), request)));
    }

    @GetMapping("/{roomId}/messages")
    public ApiResponse<ChatMessagePageResponse> messages(@AuthenticationPrincipal Jwt jwt, @PathVariable long roomId,
                                                         @RequestParam(required = false) Long cursor,
                                                         @RequestParam(required = false) Integer size) {
        return ApiResponse.ok(chatRoomService.getMessages(userId(jwt), roomId, cursor, size));
    }

    @PostMapping("/{roomId}/summary")
    public ApiResponse<ChatSummaryResponse> summarize(@AuthenticationPrincipal Jwt jwt, @PathVariable long roomId) {
        return ApiResponse.ok(chatSummaryService.summarize(userId(jwt), roomId));
    }

    @GetMapping("/{roomId}/summary/usage")
    public ApiResponse<ChatSummaryUsageResponse> summaryUsage(@AuthenticationPrincipal Jwt jwt,
                                                              @PathVariable long roomId) {
        return ApiResponse.ok(chatSummaryService.usage(userId(jwt), roomId));
    }

    @PatchMapping("/{roomId}/read")
    public ApiResponse<ChatRoomResponse> read(@AuthenticationPrincipal Jwt jwt, @PathVariable long roomId,
                                              @RequestBody ChatReadRequest request) {
        return ApiResponse.ok(chatRoomService.markRead(userId(jwt), roomId, request));
    }

    @DeleteMapping("/{roomId}/leave")
    public ApiResponse<Void> leave(@AuthenticationPrincipal Jwt jwt, @PathVariable long roomId) {
        chatRoomService.leave(userId(jwt), roomId);
        return ApiResponse.ok();
    }

    private static long userId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
