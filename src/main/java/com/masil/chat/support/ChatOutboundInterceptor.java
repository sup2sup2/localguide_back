package com.masil.chat.support;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;

/**
 * 브로커가 클라이언트로 보내는 방 메시지 중, 그 세션이 받을 권한이 없는 것(구독 뒤 방을 나간 경우)을 버립니다.
 * 로그아웃이나 탈퇴로 끊기로 한 세션에는 아직 닫히지 않았어도 아무 메시지도 보내지 않습니다.
 * 권한은 {@link ChatSessionRegistry}가 메모리에 두므로 DB를 읽지 않습니다.
 */
@Component
@RequiredArgsConstructor
public class ChatOutboundInterceptor implements ChannelInterceptor {
    private final ChatSessionRegistry sessions;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        if (SimpMessageHeaderAccessor.getMessageType(message.getHeaders()) != SimpMessageType.MESSAGE) {
            return message;
        }
        String sessionId = SimpMessageHeaderAccessor.getSessionId(message.getHeaders());
        if (sessions.isClosing(sessionId)) {
            return null;
        }
        Long roomId = ChatDestinations.roomId(SimpMessageHeaderAccessor.getDestination(message.getHeaders()));
        if (roomId == null) {
            return message;
        }
        return sessions.canReceive(sessionId, roomId) ? message : null;
    }
}
