package com.masil.file.service;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/** 파일 정리(커밋 직후, 10분마다의 재시도, 1시간마다의 쓰지 않는 업로드 정리)에만 쓰는 스레드입니다. 디스크가 느려도 채팅, 결제, 관광 정보 동기화가 밀리지 않습니다. */
@Configuration(proxyBeanMethods = false)
class FileSchedulingConfig {
    static final String SCHEDULER = "fileTaskScheduler";

    /** defaultCandidate = false라서 다른 곳에서 TaskScheduler를 타입으로 주입받을 때는 고려되지 않습니다. */
    @Bean(name = SCHEDULER, defaultCandidate = false)
    ThreadPoolTaskScheduler fileTaskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("file-cleanup-");
        return scheduler;
    }
}
