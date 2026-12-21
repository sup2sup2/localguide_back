package com.masil.content.support;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.masil.content.service.TourSyncService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 매일 03:00(한국 시간)에 TourAPI 변경분을 반영합니다(F1001-B).
 * 실행 시각은 masil.tour-api.sync-cron(환경 변수 MASIL_TOURAPI_SYNCCRON)으로 바꾸고, 값이 "-"이면 실행하지 않습니다.
 * 실패해도 다음 실행이 마지막으로 성공한 날짜부터 다시 받으므로 바로 재시도하지 않습니다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TourSyncScheduler {
    private final TourSyncService tourSync;

    @Scheduled(cron = "${masil.tour-api.sync-cron:0 0 3 * * *}", zone = TourSyncService.ZONE,
            scheduler = TourSyncSchedulingConfig.SCHEDULER)
    public void syncDaily() {
        try {
            tourSync.sync(TourSyncService.SCHEDULED);
        } catch (RuntimeException ex) {
            log.error("TourAPI sync failed: {}",
                    ex instanceof IllegalStateException ? ex.getMessage() : ex.getClass().getSimpleName());
        }
    }
}
