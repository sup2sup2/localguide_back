package com.masil.chat.support;

import java.security.Principal;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;

import com.masil.chat.dao.ChatParticipantDao;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.global.security.JwtTokens;
import com.masil.user.dao.UserDao;
import com.masil.user.domain.User;

/**
 * 클라이언트가 보낸 STOMP 프레임의 인증·권한을 확인합니다. 실패하면 예외를 던지고,
 * {@link ChatStompErrorHandler}가 ERROR 프레임(message 헤더에 에러 코드)을 보낸 뒤 연결이 끊깁니다.
 * <ul>
 *   <li>CONNECT: {@code Authorization: Bearer {accessToken}} 헤더. 없거나 유효하지 않거나 만료됐거나 회원이 없으면 UNAUTHORIZED</li>
 *   <li>SUBSCRIBE: {@code /sub/chat/rooms/{roomId}}는 참여자만(아니면 NOT_FOUND),
 *       {@code /sub/users/{userId}/chat-updates}는 본인만, {@code /user/queue/errors}는 누구나. 그 밖은 FORBIDDEN</li>
 *   <li>SEND: {@code /pub/chat/messages}만 허용(브로커 목적지로 직접 보내 남을 흉내 내지 못하게 함). 그 밖은 FORBIDDEN</li>
 *   <li>CONNECT 뒤 모든 프레임: 토큰이 만료됐으면 UNAUTHORIZED</li>
 * </ul>
 */
@Component
public class ChatStompInterceptor implements ChannelInterceptor {
    private static final String BEARER = "Bearer ";

    private final JwtDecoder decoder;
    private final UserDao users;
    private final ChatParticipantDao participants;
    private final ChatSessionRegistry sessions;

    @Autowired
    public ChatStompInterceptor(JwtTokens tokens, UserDao users, ChatParticipantDao participants,
                                ChatSessionRegistry sessions) {
        this(tokens.decoder("access"), users, participants, sessions);
    }

    ChatStompInterceptor(JwtDecoder decoder, UserDao users, ChatParticipantDao participants,
                         ChatSessionRegistry sessions) {
        this.decoder = decoder;
        this.users = users;
        this.participants = participants;
        this.sessions = sessions;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }
        StompCommand command = accessor.getCommand();
        switch (command) {
            case CONNECT, STOMP -> connect(accessor);
            case DISCONNECT -> {
            }
            case SUBSCRIBE -> subscribe(accessor, requireUser(accessor));
            case SEND -> {
                requireUser(accessor);
                if (!ChatDestinations.SEND.equals(accessor.getDestination())) {
                    throw new BusinessException(ErrorCode.FORBIDDEN);
                }
            }
            default -> requireUser(accessor);
        }
        return message;
    }

    private void connect(StompHeaderAccessor accessor) {
        String header = accessor.getFirstNativeHeader("Authorization");
        if (header == null) {
            header = accessor.getFirstNativeHeader("authorization");
        }
        if (header == null || !header.startsWith(BEARER)) {
            throw unauthorized();
        }
        Jwt jwt;
        long userId;
        try {
            jwt = decoder.decode(header.substring(BEARER.length()).trim());
            userId = Long.parseLong(jwt.getSubject());
        } catch (JwtException | NumberFormatException ex) {
            throw unauthorized();
        }
        User user = users.findById(userId).orElseThrow(ChatStompInterceptor::unauthorized);
        accessor.setUser(new UsernamePasswordAuthenticationToken(Long.toString(userId), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole()))));
        if (jwt.getExpiresAt() != null) {
            sessions.authenticated(accessor.getSessionId(), userId, jwt.getExpiresAt());
        }
    }

    private void subscribe(StompHeaderAccessor accessor, long userId) {
        String destination = accessor.getDestination();
        if (ChatDestinations.ERRORS.equals(destination)) {
            return;
        }
        Long roomId = ChatDestinations.roomId(destination);
        if (roomId != null) {
            if (!participants.exists(roomId, userId)) {
                throw new BusinessException(ErrorCode.NOT_FOUND);
            }
            sessions.allow(accessor.getSessionId(), roomId);
            return;
        }
        Long updatesUserId = ChatDestinations.updatesUserId(destination);
        if (updatesUserId == null || updatesUserId != userId) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    private long requireUser(StompHeaderAccessor accessor) {
        Principal user = accessor.getUser();
        if (user == null || sessions.isExpired(accessor.getSessionId())) {
            throw unauthorized();
        }
        try {
            return Long.parseLong(user.getName());
        } catch (NumberFormatException ex) {
            throw unauthorized();
        }
    }

    private static BusinessException unauthorized() {
        return new BusinessException(ErrorCode.UNAUTHORIZED);
    }
}
