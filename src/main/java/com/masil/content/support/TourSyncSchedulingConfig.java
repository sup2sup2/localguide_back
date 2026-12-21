package com.masil.content.support;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/** 동기화 전용 스레드를 둡니다. 지정하지 않으면 @Scheduled가 채팅(WebSocket) 스케줄러의 스레드를 쓰게 됩니다. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class TourSyncSchedulingConfig {
    static final String SCHEDULER = "tourSyncTaskScheduler";

    /** defaultCandidate = false라서 다른 곳에서 TaskScheduler를 타입으로 주입받을 때는 고려되지 않습니다. */
    @Bean(name = SCHEDULER, defaultCandidate = false)
    ThreadPoolTaskScheduler tourSyncTaskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("tour-sync-");
        return scheduler;
    }
}
