package com.masil.chat.support;

import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;
import org.springframework.web.socket.adapter.NativeWebSocketSession;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;

import jakarta.websocket.Session;
import lombok.RequiredArgsConstructor;

/**
 * 채팅 STOMP의 인증·권한 설정입니다. 엔드포인트와 브로커는 global의 WebSocketConfig에 있고,
 * 여기서는 채팅 전용 인터셉터·오류 프레임·세션 추적만 붙입니다.
 */
@Configuration(proxyBeanMethods = false)
@RequiredArgsConstructor
class ChatStompConfig implements WebSocketMessageBrokerConfigurer {
    /**
     * 받은 메시지를 처리하는 스레드 수입니다. 메시지마다 DB 연결을 쥔 채 방 잠금을 기다리므로 DB 연결 풀(기본 10)보다 적게 둡니다.
     * 기본값(CPU 수×2)이면 한 방에 몰린 메시지가 연결을 모두 잡아 서버 전체가 멈춥니다.
     */
    private static final int INBOUND_THREADS = 4;

    /**
     * 내보내는 스레드 수입니다. 읽지 않는 연결은 하나가 스레드 하나를 잡으므로 CPU 수에 맡기지 않습니다. 기본값(CPU 수×2)이면
     * 2코어 서버에서 4개뿐이라, 읽지 않는 연결 몇 개가 모든 방의 채팅을 멈춥니다. DB를 쓰지 않아 넉넉히 둬도 됩니다.
     */
    private static final int OUTBOUND_THREADS = 64;

    /**
     * 받는 쪽이 읽지 않아 쓰기가 막혀 있어도 되는 시간입니다. 넘으면 연결을 끊고, 화면은 다시 연결해 놓친 글을 읽습니다.
     * 채팅 글은 몇 KB라 운영체제의 보내기 버퍼(수십 KB 이상)에 먼저 들어가고, 버퍼가 가득 찬 채 조금도 줄지 않을 때만
     * 막힙니다. 느려도 받고 있는 휴대폰은 버퍼가 줄어 걸리지 않습니다.
     */
    private static final int SEND_TIME_LIMIT_MILLIS = 5_000;
    /** 톰캣의 쓰기 제한 시간(기본 20초) 이름입니다. 막힌 스레드는 이 시간이 지나야 풀리므로 Spring의 제한과 함께 줄입니다. */
    private static final String TOMCAT_SEND_TIMEOUT = "org.apache.tomcat.websocket.BLOCKING_SEND_TIMEOUT";

    private final ChatStompInterceptor inbound;
    private final ChatOutboundInterceptor outbound;
    private final ChatStompErrorHandler errorHandler;
    private final ChatSessionRegistry sessions;

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.setErrorHandler(errorHandler);
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(inbound).taskExecutor().corePoolSize(INBOUND_THREADS);
    }

    @Override
    public void configureClientOutboundChannel(ChannelRegistration registration) {
        registration.interceptors(outbound).taskExecutor().corePoolSize(OUTBOUND_THREADS);
    }

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registration) {
        registration.setSendTimeLimit(SEND_TIME_LIMIT_MILLIS);
        registration.addDecoratorFactory(handler -> new SessionTrackingHandler(handler, sessions));
    }

    /** 열리고 닫히는 WebSocket 세션을 {@link ChatSessionRegistry}에 알립니다. */
    private static final class SessionTrackingHandler extends WebSocketHandlerDecorator {
        private final ChatSessionRegistry sessions;

        private SessionTrackingHandler(WebSocketHandler delegate, ChatSessionRegistry sessions) {
            super(delegate);
            this.sessions = sessions;
        }

        @Override
        public void afterConnectionEstablished(WebSocketSession session) throws Exception {
            if (session instanceof NativeWebSocketSession container
                    && container.getNativeSession() instanceof Session tomcat) {
                tomcat.getUserProperties().put(TOMCAT_SEND_TIMEOUT, (long) SEND_TIME_LIMIT_MILLIS);
            }
            sessions.opened(session);
            super.afterConnectionEstablished(session);
        }

        @Override
        public void afterConnectionClosed(WebSocketSession session, CloseStatus closeStatus) throws Exception {
            sessions.closed(session.getId());
            super.afterConnectionClosed(session, closeStatus);
        }
    }
}
