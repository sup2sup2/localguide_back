package com.masil.chat.service;

import org.springframework.messaging.simp.SimpMessageSendingOperations;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import com.masil.auth.dto.LogoutEvent;
import com.masil.chat.dto.ChatAccessEvent;
import com.masil.chat.dto.ChatBroadcastEvent;
import com.masil.chat.support.ChatDestinations;
import com.masil.chat.support.ChatSessionRegistry;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 트랜잭션이 커밋된 뒤에만 실시간 메시지를 보내고 세션 권한을 바꿉니다(@TransactionalEventListener 기본 AFTER_COMMIT).
 * 롤백되면 아무것도 하지 않습니다. 보낼 내용은 트랜잭션 안에서 다 만들어 두었으므로 여기서는 DB를 읽지 않습니다.
 * 전송이 실패해도 이미 커밋된 요청을 실패로 만들지 않고 로그만 남깁니다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class ChatBroadcaster {
    private final SimpMessageSendingOperations messaging;
    private final ChatSessionRegistry sessions;

    @TransactionalEventListener
    public void broadcast(ChatBroadcastEvent event) {
        try {
            if (event.getMessage() != null) {
                messaging.convertAndSend(ChatDestinations.room(event.getRoomId()), event.getMessage());
            }
            event.getRoomUpdates().forEach((userId, room) ->
                    messaging.convertAndSend(ChatDestinations.userUpdates(userId), room));
        } catch (RuntimeException ex) {
            log.warn("Chat broadcast failed. roomId={}", event.getRoomId(), ex);
        }
    }

    @TransactionalEventListener
    public void changeAccess(ChatAccessEvent event) {
        switch (event.getType()) {
            case GRANT -> sessions.grant(event.getUserId(), event.getRoomId());
            case REVOKE -> sessions.revoke(event.getUserId(), event.getRoomId());
            case CLOSE_USER -> sessions.closeUser(event.getUserId());
        }
    }

    @TransactionalEventListener
    public void closeLoggedOut(LogoutEvent event) {
        sessions.closeLoginSession(event.getSessionId());
    }
}
