package com.masil.global.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * STOMP over WebSocket 설정입니다(docs/features/chat-files.md "WebSocket (STOMP)").
 * 연결 인증·구독 권한은 채팅 기능(com.masil.chat.support)이 따로 붙입니다.
 * <ul>
 *   <li>엔드포인트 {@code /ws-stomp}: 허용 출처를 따로 두지 않아 Spring 기본대로 같은 출처(Origin이 요청 주소와 같음)와
 *       Origin이 없는 요청만 받습니다. refresh·logout·agreements의 Origin 검사와 같은 기준이며,
 *       프록시 뒤에서는 X-Forwarded-* 로 바뀐 공개 주소를 씁니다.</li>
 *   <li>구독(브로커) {@code /sub}, 보내기(애플리케이션) {@code /pub}, 세션별 오류 {@code /user/queue/errors}</li>
 *   <li>heartbeat: 서버와 클라이언트가 10초마다 신호를 주고받습니다. 닫힘 신호 없이 끊긴 연결을 양쪽이 알아채기 위해서이고,
 *       서버는 30초 동안 아무것도 받지 못하면 연결을 닫습니다. CONNECT에 heart-beat를 보내지 않는 클라이언트에는 적용하지 않습니다.</li>
 *   <li>서버가 한 연결로 보내는 프레임은 순서를 지킵니다. 받는 쪽 순서 보장(setPreserveReceiveOrder)은 켜지 않습니다.
 *       켜면 인증·권한 실패가 다른 스레드에서 로그로만 남고 ERROR 프레임이 가지 않기 때문입니다.</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
@EnableWebSocketMessageBroker
class WebSocketConfig implements WebSocketMessageBrokerConfigurer {
    private static final long HEARTBEAT_MILLIS = 10_000;

    private final TaskScheduler heartbeatScheduler;

    /** 이 설정이 만드는 브로커의 스케줄러를 그대로 씁니다. 서로를 기다리지 않도록 처음 쓸 때 가져옵니다. */
    WebSocketConfig(@Lazy @Qualifier("messageBrokerTaskScheduler") TaskScheduler heartbeatScheduler) {
        this.heartbeatScheduler = heartbeatScheduler;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws-stomp");
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/sub", "/queue")
                .setHeartbeatValue(new long[] {HEARTBEAT_MILLIS, HEARTBEAT_MILLIS})
                .setTaskScheduler(heartbeatScheduler);
        registry.setApplicationDestinationPrefixes("/pub");
        registry.setUserDestinationPrefix("/user");
        registry.setPreservePublishOrder(true);
    }
}
