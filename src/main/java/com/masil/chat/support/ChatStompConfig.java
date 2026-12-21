package com.masil.chat.support;

import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;

import lombok.RequiredArgsConstructor;

/**
 * 채팅 STOMP의 인증·권한 설정입니다. 엔드포인트와 브로커는 global의 WebSocketConfig에 있고,
 * 여기서는 채팅 전용 인터셉터·오류 프레임·세션 추적만 붙입니다.
 */
@Configuration(proxyBeanMethods = false)
@RequiredArgsConstructor
class ChatStompConfig implements WebSocketMessageBrokerConfigurer {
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
        registration.interceptors(inbound);
    }

    @Override
    public void configureClientOutboundChannel(ChannelRegistration registration) {
        registration.interceptors(outbound);
    }

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registration) {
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
