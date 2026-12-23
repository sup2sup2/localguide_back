package com.masil.file.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 디스크 삭제가 실패했거나 정리 전에 서버가 꺼져 남은 삭제 대기 파일을 10분마다 다시 정리합니다.
 * 올리기만 하고 하루 넘게 쓰지 않은 파일은 1시간마다 정리합니다.
 * 시작하고 5분 뒤부터 돕니다. 실패하면 로그만 남기고 다음 실행 때 다시 시도합니다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class FileCleanupScheduler {
    private final FileCleanupService cleanup;

    @Scheduled(initialDelay = 300_000, fixedDelay = 600_000, scheduler = FileSchedulingConfig.SCHEDULER)
    public void retryPendingDeletes() {
        try {
            int purged = cleanup.retryPendingDeletes();
            if (purged > 0) {
                log.info("Pending file cleanup finished. purged={}", purged);
            }
        } catch (RuntimeException ex) {
            log.error("Pending file cleanup failed", ex);
        }
    }

    @Scheduled(initialDelay = 300_000, fixedDelay = 3_600_000, scheduler = FileSchedulingConfig.SCHEDULER)
    public void purgeAbandoned() {
        try {
            int purged = cleanup.purgeAbandoned();
            if (purged > 0) {
                log.info("Abandoned upload cleanup finished. purged={}", purged);
            }
        } catch (RuntimeException ex) {
            log.error("Abandoned upload cleanup failed", ex);
        }
    }
}
