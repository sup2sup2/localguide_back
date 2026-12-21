package com.masil.chat.support;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import lombok.extern.slf4j.Slf4j;

/**
 * 열린 WebSocket 세션과 그 세션의 회원·토큰 만료·방 수신 권한을 서버 메모리에 둡니다(서버 한 대 기준).
 * <ul>
 *   <li>CONNECT 때 받은 액세스 토큰이 만료되면 연결을 끊습니다. 클라이언트는 토큰을 갱신한 뒤 다시 연결합니다.</li>
 *   <li>방을 나가면 기존 구독이 남아 있어도 그 방 메시지가 가지 않게 합니다({@link ChatOutboundInterceptor}).</li>
 *   <li>탈퇴하면 그 회원의 연결을 모두 끊습니다.</li>
 * </ul>
 */
@Slf4j
@Component
public class ChatSessionRegistry implements DisposableBean {
    static final CloseStatus TOKEN_EXPIRED = CloseStatus.POLICY_VIOLATION.withReason("Access token expired");
    static final CloseStatus USER_REMOVED = CloseStatus.POLICY_VIOLATION.withReason("User withdrawn");

    private final Map<String, Entry> sessions = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler;
    private final Clock clock;

    public ChatSessionRegistry() {
        this(Clock.systemUTC());
    }

    ChatSessionRegistry(Clock clock) {
        this.clock = clock;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "chat-session-expiry");
            thread.setDaemon(true);
            return thread;
        });
    }

    void opened(WebSocketSession session) {
        sessions.put(session.getId(), new Entry(session));
    }

    void closed(String sessionId) {
        Entry entry = sessions.remove(sessionId);
        if (entry != null && entry.expiry != null) {
            entry.expiry.cancel(false);
        }
    }

    /** CONNECT 인증에 성공한 세션입니다. expiresAt에 연결을 끊도록 예약합니다. */
    void authenticated(String sessionId, long userId, Instant expiresAt) {
        Entry entry = sessions.get(sessionId);
        if (entry == null) {
            return;
        }
        entry.userId = userId;
        entry.expiresAt = expiresAt;
        long delay = Math.max(0, Duration.between(clock.instant(), expiresAt).toMillis());
        entry.expiry = scheduler.schedule(() -> close(entry, TOKEN_EXPIRED), delay, TimeUnit.MILLISECONDS);
    }

    /** 토큰이 만료된 세션이면 true입니다. 모르는 세션은 false입니다. */
    boolean isExpired(String sessionId) {
        Entry entry = sessionId == null ? null : sessions.get(sessionId);
        return entry != null && entry.expiresAt != null && !clock.instant().isBefore(entry.expiresAt);
    }

    /** 방 구독을 허락한 세션입니다. */
    void allow(String sessionId, long roomId) {
        Entry entry = sessionId == null ? null : sessions.get(sessionId);
        if (entry != null) {
            entry.rooms.add(roomId);
        }
    }

    /** 이 세션이 방 메시지를 받아도 되면 true입니다. */
    boolean canReceive(String sessionId, long roomId) {
        Entry entry = sessionId == null ? null : sessions.get(sessionId);
        return entry != null && entry.rooms.contains(roomId);
    }

    /** 방에 (다시) 들어온 회원의 열린 세션이 그 방 메시지를 받게 합니다. 구독하지 않았으면 영향이 없습니다. */
    public void grant(long userId, long roomId) {
        sessions.values().stream().filter(entry -> entry.isUser(userId)).forEach(entry -> entry.rooms.add(roomId));
    }

    /** 방을 나간 회원의 열린 세션에 그 방 메시지가 더 가지 않게 합니다. */
    public void revoke(long userId, long roomId) {
        sessions.values().stream().filter(entry -> entry.isUser(userId)).forEach(entry -> entry.rooms.remove(roomId));
    }

    /** 회원의 연결을 모두 끊습니다. */
    public void closeUser(long userId) {
        sessions.values().stream().filter(entry -> entry.isUser(userId)).forEach(entry -> close(entry, USER_REMOVED));
    }

    @Override
    public void destroy() {
        scheduler.shutdownNow();
    }

    private void close(Entry entry, CloseStatus status) {
        try {
            if (entry.session.isOpen()) {
                entry.session.close(status);
            }
        } catch (IOException | RuntimeException ex) {
            log.debug("WebSocket session close failed. sessionId={}", entry.session.getId(), ex);
        }
    }

    private static final class Entry {
        private final WebSocketSession session;
        private final Set<Long> rooms = ConcurrentHashMap.newKeySet();
        private volatile Long userId;
        private volatile Instant expiresAt;
        private volatile ScheduledFuture<?> expiry;

        private Entry(WebSocketSession session) {
            this.session = session;
        }

        private boolean isUser(long id) {
            return userId != null && userId == id;
        }
    }
}
