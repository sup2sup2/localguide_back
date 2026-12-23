package com.masil.chat.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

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
        sessions.authenticated("a", 1L, "login-1", Instant.now().plusSeconds(3600));
        sessions.authenticated("b", 2L, null, Instant.now().plusSeconds(3600));
    }

    @AfterEach
    void tearDown() {
        sessions.destroy();
    }

    @Test
    void revokeAndGrantChangeRoomDeliveryForAllSessionsOfTheUser() {
        sessions.allowIf("a", 5L, () -> true);
        sessions.allowIf("b", 5L, () -> true);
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
        sessions.authenticated("c", 3L, null, Instant.now().plusMillis(50));

        verify(expiring, timeout(2000)).close(ChatSessionRegistry.TOKEN_EXPIRED);
        assertThat(sessions.isExpired("c")).isTrue();
        verify(first, never()).close(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void closeUserClosesOnlyThatUsersSessionsAndClosedSessionsAreForgotten() throws Exception {
        sessions.closeUser(1L);
        verify(first, timeout(2000)).close(ChatSessionRegistry.USER_REMOVED);
        verify(second, never()).close(org.mockito.ArgumentMatchers.any());

        sessions.allowIf("b", 5L, () -> true);
        sessions.closed("b");
        assertThat(sessions.canReceive("b", 5L)).isFalse();
    }

    @Test
    void closeLoginSessionClosesOnlyThatLogin() throws Exception {
        WebSocketSession otherDevice = session("c");
        sessions.opened(otherDevice);
        sessions.authenticated("c", 1L, "login-2", Instant.now().plusSeconds(3600));

        sessions.closeLoginSession("login-1");

        verify(first, timeout(2000)).close(ChatSessionRegistry.LOGGED_OUT);
        verify(second, never()).close(org.mockito.ArgumentMatchers.any());
        verify(otherDevice, never()).close(org.mockito.ArgumentMatchers.any());
    }

    /** 읽지 않는 연결은 닫기가 몇 초 막힙니다. 요청 스레드와 다른 연결은 기다리지 않고, 그 연결은 바로 아무것도 받지 못합니다. */
    @Test
    void aStuckConnectionDoesNotHoldTheRequestOrOtherConnections() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(call -> release.await(10, TimeUnit.SECONDS)).when(first).close(any());
        WebSocketSession sameUser = session("c");
        sessions.opened(sameUser);
        sessions.authenticated("c", 1L, "login-2", Instant.now().plusSeconds(3600));
        sessions.allowIf("a", 5L, () -> true);
        ChatOutboundInterceptor outbound = new ChatOutboundInterceptor(sessions);
        Message<byte[]> updates = MessageBuilder.createMessage(new byte[0], headers("a", "/sub/users/1/chat-updates"));
        try {
            assertTimeoutPreemptively(Duration.ofSeconds(2), () -> sessions.closeUser(1L));

            assertThat(sessions.isExpired("a")).isTrue();
            assertThat(outbound.preSend(roomMessage("a", 5L), mock(MessageChannel.class))).isNull();
            assertThat(outbound.preSend(updates, mock(MessageChannel.class))).isNull();
            verify(sameUser, timeout(2000)).close(ChatSessionRegistry.USER_REMOVED);

            WebSocketSession expiring = session("d");
            sessions.opened(expiring);
            sessions.authenticated("d", 4L, null, Instant.now().plusMillis(50));
            verify(expiring, timeout(2000)).close(ChatSessionRegistry.TOKEN_EXPIRED);
        } finally {
            release.countDown();
        }
    }

    /** 서버가 꺼지는 중에 끝난 로그아웃과 탈퇴는 오류 없이 지나갑니다. 연결은 서버가 꺼지면서 끊깁니다. */
    @Test
    void closingAfterShutdownDoesNotFail() {
        sessions.destroy();
        sessions.closeLoginSession("login-1");
        assertThat(sessions.isExpired("a")).isTrue();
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
