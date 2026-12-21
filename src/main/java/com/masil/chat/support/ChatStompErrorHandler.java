package com.masil.chat.support;

import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.util.MimeTypeUtils;
import org.springframework.web.socket.messaging.StompSubProtocolErrorHandler;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.global.web.ApiResponse;

import lombok.RequiredArgsConstructor;
import tools.jackson.databind.ObjectMapper;

/**
 * 인증·권한 실패 등으로 클라이언트 프레임을 처리하지 못했을 때 보내는 STOMP ERROR 프레임입니다.
 * message 헤더에 에러 코드(예: UNAUTHORIZED), 본문에 공통 응답 형식 JSON을 담습니다. ERROR 뒤에는 연결이 끊깁니다.
 */
@Component
@RequiredArgsConstructor
public class ChatStompErrorHandler extends StompSubProtocolErrorHandler {
    private final ObjectMapper json;

    @Override
    public Message<byte[]> handleClientMessageProcessingError(Message<byte[]> clientMessage, Throwable ex) {
        ErrorCode code = errorCode(ex);
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.ERROR);
        accessor.setMessage(code.getCode());
        accessor.setContentType(MimeTypeUtils.APPLICATION_JSON);
        if (clientMessage != null) {
            StompHeaderAccessor client = MessageHeaderAccessor.getAccessor(clientMessage, StompHeaderAccessor.class);
            if (client != null && client.getReceipt() != null) {
                accessor.setReceiptId(client.getReceipt());
            }
        }
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(json.writeValueAsBytes(ApiResponse.error(code)),
                accessor.getMessageHeaders());
    }

    /** 원인 중 BusinessException의 코드, 없으면 INVALID_REQUEST(프레임 형식 오류 등)입니다. */
    static ErrorCode errorCode(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof BusinessException business) {
                return business.getErrorCode();
            }
        }
        return ErrorCode.INVALID_REQUEST;
    }
}
