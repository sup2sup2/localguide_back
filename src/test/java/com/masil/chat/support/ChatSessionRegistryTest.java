package com.masil.chat.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.web.socket.WebSocketSession;

class ChatSessionRegistryTest {
    private ChatSessionRegistry sessions;
    private WebSocketSession first;
    private WebSocketSession second;

    @BeforeEach
    void setUp() {
        sessions = new ChatSessionRegistry();
        first = session("a");
        second = session("b");
        sessions.opened(first);
        sessions.opened(second);
        sessions.authenticated("a", 1L, Instant.now().plusSeconds(3600));
        sessions.authenticated("b", 2L, Instant.now().plusSeconds(3600));
    }

    @AfterEach
    void tearDown() {
        sessions.destroy();
    }

    @Test
    void revokeAndGrantChangeRoomDeliveryForAllSessionsOfTheUser() {
        sessions.allow("a", 5L);
        sessions.allow("b", 5L);
        ChatOutboundInterceptor outbound = new ChatOutboundInterceptor(sessions);

        sessions.revoke(1L, 5L);
        assertThat(outbound.preSend(roomMessage("a", 5L), mock(MessageChannel.class))).isNull();
        assertThat(outbound.preSend(roomMessage("b", 5L), mock(MessageChannel.class))).isNotNull();

        sessions.grant(1L, 5L);
        assertThat(outbound.preSend(roomMessage("a", 5L), mock(MessageChannel.class))).isNotNull();
        // 방 메시지가 아닌 목적지는 막지 않습니다.
        Message<byte[]> updates = MessageBuilder.createMessage(new byte[0], headers("a", "/sub/users/1/chat-updates"));
        assertThat(outbound.preSend(updates, mock(MessageChannel.class))).isSameAs(updates);
    }

    @Test
    void tokenExpiryClosesTheConnection() throws Exception {
        WebSocketSession expiring = session("c");
        sessions.opened(expiring);
        sessions.authenticated("c", 3L, Instant.now().plusMillis(50));

        verify(expiring, timeout(2000)).close(ChatSessionRegistry.TOKEN_EXPIRED);
        assertThat(sessions.isExpired("c")).isTrue();
        verify(first, never()).close(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void closeUserClosesOnlyThatUsersSessionsAndClosedSessionsAreForgotten() throws Exception {
        sessions.closeUser(1L);
        verify(first).close(ChatSessionRegistry.USER_REMOVED);
        verify(second, never()).close(org.mockito.ArgumentMatchers.any());

        sessions.allow("b", 5L);
        sessions.closed("b");
        assertThat(sessions.canReceive("b", 5L)).isFalse();
    }

    private static WebSocketSession session(String id) {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn(id);
        when(session.isOpen()).thenReturn(true);
        return session;
    }

    private static Message<byte[]> roomMessage(String sessionId, long roomId) {
        return MessageBuilder.createMessage(new byte[0], headers(sessionId, ChatDestinations.room(roomId)));
    }

    private static org.springframework.messaging.MessageHeaders headers(String sessionId, String destination) {
        SimpMessageHeaderAccessor accessor = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        accessor.setSessionId(sessionId);
        accessor.setDestination(destination);
        return accessor.getMessageHeaders();
    }
}
