package com.masil.payment.service;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/** 환불과 결제 확인에만 쓰는 스레드입니다. 토스가 느려도 채팅이나 관광 정보 동기화가 밀리지 않습니다. */
@Configuration(proxyBeanMethods = false)
class PaymentSchedulingConfig {
    static final String SCHEDULER = "paymentTaskScheduler";

    /** defaultCandidate = false라서 다른 곳에서 TaskScheduler를 타입으로 주입받을 때는 고려되지 않습니다. */
    @Bean(name = SCHEDULER, defaultCandidate = false)
    ThreadPoolTaskScheduler paymentTaskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("payment-");
        return scheduler;
    }
}
