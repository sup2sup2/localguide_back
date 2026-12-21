package com.masil.chat.controller;

import java.security.Principal;

import org.springframework.messaging.converter.MessageConversionException;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.handler.annotation.support.MethodArgumentNotValidException;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.stereotype.Controller;

import com.masil.chat.dto.ChatMessageSendRequest;
import com.masil.chat.service.ChatMessageService;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.global.web.ApiResponse;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 채팅 메시지 보내기(STOMP {@code SEND /pub/chat/messages})입니다. 저장한 메시지는 커밋 후
 * {@code /sub/chat/rooms/{roomId}}로 나갑니다. 처리 오류는 보낸 세션의 {@code /user/queue/errors}로
 * 공통 응답 형식({ success:false, code, message, data:null })을 돌려주고 연결은 유지합니다.
 */
@Slf4j
@Controller
@RequiredArgsConstructor
public class ChatMessageController {
    private final ChatMessageService messageService;

    @MessageMapping("/chat/messages")
    public void send(Principal principal, @Payload ChatMessageSendRequest request) {
        messageService.send(Long.parseLong(principal.getName()), request);
    }

    @MessageExceptionHandler
    @SendToUser(destinations = "/queue/errors", broadcast = false)
    public ApiResponse<Void> handleError(Exception ex) {
        if (ex instanceof BusinessException business) {
            return ApiResponse.error(business.getErrorCode());
        }
        if (ex instanceof MessageConversionException || ex instanceof MethodArgumentNotValidException) {
            return ApiResponse.error(ErrorCode.INVALID_REQUEST);
        }
        log.error("Unhandled chat message exception", ex);
        return ApiResponse.error(ErrorCode.INTERNAL_ERROR);
    }
}
