package com.masil.chat.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.web.socket.WebSocketSession;

import com.masil.chat.dao.ChatParticipantDao;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.user.dao.UserDao;
import com.masil.user.domain.User;

class ChatStompInterceptorTest {
    private static final String SESSION = "s1";
    private static final MessageChannel CHANNEL = mock(MessageChannel.class);

    private JwtDecoder decoder;
    private UserDao users;
    private ChatParticipantDao participants;
    private ChatSessionRegistry sessions;
    private ChatStompInterceptor interceptor;

    @BeforeEach
    void setUp() {
        decoder = mock(JwtDecoder.class);
        users = mock(UserDao.class);
        participants = mock(ChatParticipantDao.class);
        sessions = new ChatSessionRegistry();
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn(SESSION);
        sessions.opened(session);
        interceptor = new ChatStompInterceptor(decoder, users, participants, sessions);
        when(decoder.decode("good")).thenReturn(jwt("1", Instant.now().plusSeconds(3600)));
        when(decoder.decode("bad")).thenThrow(new BadJwtException("expired"));
        when(decoder.decode("odd")).thenReturn(jwt("abc", Instant.now().plusSeconds(3600)));
        when(decoder.decode("gone")).thenReturn(jwt("9", Instant.now().plusSeconds(3600)));
        when(users.findById(1L)).thenReturn(Optional.of(
                new User(1L, "GOOGLE", "p1", "여행자", "USER", null, null, null, null)));
    }

    @AfterEach
    void tearDown() {
        sessions.destroy();
    }

    @Test
    void connectWithValidBearerTokenSetsPrincipal() {
        Message<?> result = interceptor.preSend(connect("Bearer good"), CHANNEL);

        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(result, StompHeaderAccessor.class);
        assertThat(accessor.getUser()).isNotNull();
        assertThat(accessor.getUser().getName()).isEqualTo("1");
        assertThat(sessions.isExpired(SESSION)).isFalse();
    }

    @Test
    void connectWithoutValidTokenOrUserIsUnauthorized() {
        assertError(() -> interceptor.preSend(connect(null), CHANNEL), ErrorCode.UNAUTHORIZED);
        assertError(() -> interceptor.preSend(connect("good"), CHANNEL), ErrorCode.UNAUTHORIZED);
        assertError(() -> interceptor.preSend(connect("Bearer bad"), CHANNEL), ErrorCode.UNAUTHORIZED);
        assertError(() -> interceptor.preSend(connect("Bearer odd"), CHANNEL), ErrorCode.UNAUTHORIZED);
        assertError(() -> interceptor.preSend(connect("Bearer gone"), CHANNEL), ErrorCode.UNAUTHORIZED);
    }

    @Test
    void subscribeRules() {
        when(participants.exists(5L, 1L)).thenReturn(true);

        interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/sub/chat/rooms/5", 1L), CHANNEL);
        assertThat(sessions.canReceive(SESSION, 5L)).isTrue();
        interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/sub/users/1/chat-updates", 1L), CHANNEL);
        interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/user/queue/errors", 1L), CHANNEL);

        assertError(() -> interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/sub/chat/rooms/6", 1L), CHANNEL),
                ErrorCode.NOT_FOUND);
        assertError(() -> interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/sub/users/2/chat-updates", 1L),
                CHANNEL), ErrorCode.FORBIDDEN);
        assertError(() -> interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/queue/errors-users1", 1L), CHANNEL),
                ErrorCode.FORBIDDEN);
        assertError(() -> interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/sub/chat/rooms/5", null), CHANNEL),
                ErrorCode.UNAUTHORIZED);
        assertThat(sessions.canReceive(SESSION, 6L)).isFalse();
    }

    @Test
    void sendOnlyToTheApplicationDestination() {
        interceptor.preSend(frame(StompCommand.SEND, "/pub/chat/messages", 1L), CHANNEL);

        assertError(() -> interceptor.preSend(frame(StompCommand.SEND, "/sub/chat/rooms/5", 1L), CHANNEL),
                ErrorCode.FORBIDDEN);
        assertError(() -> interceptor.preSend(frame(StompCommand.SEND, "/pub/chat/messages", null), CHANNEL),
                ErrorCode.UNAUTHORIZED);
    }

    @Test
    void framesAfterTokenExpiryAreUnauthorized() {
        when(decoder.decode("short")).thenReturn(jwt("1", Instant.now().minusSeconds(1)));
        interceptor.preSend(connect("Bearer short"), CHANNEL);

        assertError(() -> interceptor.preSend(frame(StompCommand.SEND, "/pub/chat/messages", 1L), CHANNEL),
                ErrorCode.UNAUTHORIZED);
    }

    private static Message<byte[]> connect(String authorization) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        if (authorization != null) {
            accessor.setNativeHeader("Authorization", authorization);
        }
        return build(accessor);
    }

    private static Message<byte[]> frame(StompCommand command, String destination, Long userId) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        accessor.setDestination(destination);
        if (command == StompCommand.SUBSCRIBE) {
            accessor.setSubscriptionId("sub-0");
        }
        if (userId != null) {
            accessor.setUser(new UsernamePasswordAuthenticationToken(Long.toString(userId), null));
        }
        return build(accessor);
    }

    private static Message<byte[]> build(StompHeaderAccessor accessor) {
        accessor.setSessionId(SESSION);
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    private static Jwt jwt(String subject, Instant expiresAt) {
        return Jwt.withTokenValue("t").header("alg", "HS256").subject(subject)
                .issuedAt(expiresAt.minusSeconds(3600)).expiresAt(expiresAt).build();
    }

    private static void assertError(ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(code));
    }
}
