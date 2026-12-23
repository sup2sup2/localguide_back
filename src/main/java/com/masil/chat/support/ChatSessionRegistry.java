package com.masil.chat.support;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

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
 *   <li>탈퇴하면 그 회원의 연결을 모두, 로그아웃하거나 토큰 재사용으로 폐기되면 그 로그인 세션의 연결만 끊습니다.</li>
 * </ul>
 */
@Slf4j
@Component
public class ChatSessionRegistry implements DisposableBean {
    static final CloseStatus TOKEN_EXPIRED = CloseStatus.POLICY_VIOLATION.withReason("Access token expired");
    static final CloseStatus USER_REMOVED = CloseStatus.POLICY_VIOLATION.withReason("User withdrawn");
    /** 화면은 1008이면 토큰을 갱신해 보고, 끝난 세션이라 401을 받아 다시 연결하지 않습니다. */
    static final CloseStatus LOGGED_OUT = CloseStatus.POLICY_VIOLATION.withReason("Logged out");
    /** 읽지 않는 연결은 하나가 스레드 하나를 몇 초 잡으므로, 다른 연결의 닫기가 밀리지 않게 여러 개 둡니다. */
    private static final int CLOSE_THREADS = 16;

    private final Map<String, Entry> sessions = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler;
    private final ThreadPoolExecutor closer;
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
        closer = new ThreadPoolExecutor(CLOSE_THREADS, CLOSE_THREADS, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(),
                task -> {
                    Thread thread = new Thread(task, "chat-session-close");
                    thread.setDaemon(true);
                    return thread;
                });
        closer.allowCoreThreadTimeOut(true);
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

    /**
     * CONNECT 인증에 성공한 세션입니다. expiresAt에 연결을 끊도록 예약합니다.
     * loginSessionId는 액세스 토큰의 로그인 세션 번호이고, 그 번호를 넣기 전에 발급한 토큰이면 null입니다.
     */
    void authenticated(String sessionId, long userId, String loginSessionId, Instant expiresAt) {
        Entry entry = sessions.get(sessionId);
        if (entry == null) {
            return;
        }
        entry.userId = userId;
        entry.loginSessionId = loginSessionId;
        entry.expiresAt = expiresAt;
        long delay = Math.max(0, Duration.between(clock.instant(), expiresAt).toMillis());
        entry.expiry = scheduler.schedule(() -> close(entry, TOKEN_EXPIRED), delay, TimeUnit.MILLISECONDS);
    }

    /** 토큰이 만료됐거나 끊기로 한 세션이면 true입니다. 모르는 세션은 false입니다. */
    boolean isExpired(String sessionId) {
        Entry entry = sessionId == null ? null : sessions.get(sessionId);
        return entry != null && (entry.closing
                || entry.expiresAt != null && !clock.instant().isBefore(entry.expiresAt));
    }

    /**
     * 참여자이면 이 세션이 방 메시지를 받게 하고 true를 돌려줍니다.
     * 확인하는 동안에는 아직 받지 못하고, 그사이 {@link #revoke}되면 참여자로 읽었어도 허락하지 않습니다. 확인만 하고 권한을 주면
     * 먼저 끝난 나가기를 덮어써, 나간 사람이 계속 받습니다.
     */
    boolean allowIf(String sessionId, long roomId, BooleanSupplier participant) {
        Entry entry = sessionId == null ? null : sessions.get(sessionId);
        if (entry == null) {
            return participant.getAsBoolean();
        }
        entry.checking.add(roomId);
        try {
            return participant.getAsBoolean() && entry.confirm(roomId);
        } finally {
            entry.checking.remove(roomId);
        }
    }

    /** 이 세션이 방 메시지를 받아도 되면 true입니다. */
    boolean canReceive(String sessionId, long roomId) {
        Entry entry = sessionId == null ? null : sessions.get(sessionId);
        return entry != null && !entry.closing && entry.rooms.contains(roomId);
    }

    /** 끊기로 한 세션이면 true입니다. 실제로 닫힐 때까지 아무 메시지도 보내지 않습니다. */
    boolean isClosing(String sessionId) {
        Entry entry = sessionId == null ? null : sessions.get(sessionId);
        return entry != null && entry.closing;
    }

    /** 방에 (다시) 들어온 회원의 열린 세션이 그 방 메시지를 받게 합니다. 구독하지 않았으면 영향이 없습니다. */
    public void grant(long userId, long roomId) {
        sessions.values().stream().filter(entry -> entry.isUser(userId)).forEach(entry -> entry.rooms.add(roomId));
    }

    /** 방을 나간 회원의 열린 세션에 그 방 메시지가 더 가지 않게 합니다. */
    public void revoke(long userId, long roomId) {
        sessions.values().stream().filter(entry -> entry.isUser(userId)).forEach(entry -> entry.revoke(roomId));
    }

    /** 회원의 연결을 모두 끊습니다. */
    public void closeUser(long userId) {
        sessions.values().stream().filter(entry -> entry.isUser(userId)).forEach(entry -> close(entry, USER_REMOVED));
    }

    /** 로그인 세션 하나의 연결만 끊습니다. 같은 회원의 다른 기기는 그대로입니다. */
    public void closeLoginSession(String loginSessionId) {
        sessions.values().stream().filter(entry -> loginSessionId.equals(entry.loginSessionId))
                .forEach(entry -> close(entry, LOGGED_OUT));
    }

    /** 남은 닫기는 기다리지 않습니다. 열린 연결은 서버가 꺼지면서 모두 끊깁니다. */
    @Override
    public void destroy() {
        scheduler.shutdownNow();
        closer.shutdown();
    }

    /**
     * 바로 메시지를 막고, 닫기는 다른 스레드에 맡깁니다. 읽지 않는 연결은 닫기가 몇 초 막히는데, 커밋 직후의 요청 스레드에서 닫으면
     * 그동안 DB 연결까지 쥐고 있습니다.
     */
    private void close(Entry entry, CloseStatus status) {
        entry.closing = true;
        try {
            closer.execute(() -> closeNow(entry, status));
        } catch (RejectedExecutionException ex) {
            log.debug("WebSocket session is left to the server shutdown. sessionId={}", entry.session.getId());
        }
    }

    private static void closeNow(Entry entry, CloseStatus status) {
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
        /** 참여를 확인하는 중인 방입니다. */
        private final Set<Long> checking = ConcurrentHashMap.newKeySet();
        private volatile boolean closing;
        private volatile Long userId;
        private volatile String loginSessionId;
        private volatile Instant expiresAt;
        private volatile ScheduledFuture<?> expiry;

        private Entry(WebSocketSession session) {
            this.session = session;
        }

        /** 확인하는 동안 회수되지 않았으면 허락합니다. 회수된 뒤 다시 들어왔으면 이미 허락돼 있습니다. */
        private synchronized boolean confirm(long roomId) {
            if (checking.remove(roomId)) {
                rooms.add(roomId);
            }
            return rooms.contains(roomId);
        }

        private synchronized void revoke(long roomId) {
            checking.remove(roomId);
            rooms.remove(roomId);
        }

        private boolean isUser(long id) {
            return userId != null && userId == id;
        }
    }
}
