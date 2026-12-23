package com.masil.payment.service;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * 환불과 결제 확인에 쓰는 스레드와 정산에 쓰는 스레드입니다. 토스가 느려도 채팅, 관광 정보 동기화, 정산이 밀리지 않습니다.
 * 같은 결제를 동시에 취소하지 않도록 환불과 결제 확인은 스레드 하나에서 차례로 합니다.
 */
@Configuration(proxyBeanMethods = false)
class PaymentSchedulingConfig {
    static final String SCHEDULER = "paymentTaskScheduler";
    /** 토스를 부르지 않는 정산만 씁니다. */
    static final String SETTLEMENT_SCHEDULER = "settlementTaskScheduler";

    /** defaultCandidate = false라서 다른 곳에서 TaskScheduler를 타입으로 주입받을 때는 고려되지 않습니다. */
    @Bean(name = SCHEDULER, defaultCandidate = false)
    ThreadPoolTaskScheduler paymentTaskScheduler() {
        return singleThread("payment-");
    }

    @Bean(name = SETTLEMENT_SCHEDULER, defaultCandidate = false)
    ThreadPoolTaskScheduler settlementTaskScheduler() {
        return singleThread("settlement-");
    }

    private static ThreadPoolTaskScheduler singleThread(String namePrefix) {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix(namePrefix);
        return scheduler;
    }
}
