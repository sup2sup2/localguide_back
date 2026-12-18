package com.masil.content.support;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.masil.content.service.TourInitialLoadService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * masil.tour-api.initial-load=true일 때 서버 시작 직후 TourAPI 최초 적재를 한 번 실행합니다.
 * 환경 변수로는 MASIL_TOURAPI_INITIALLOAD=true입니다. 이미 성공한 이력이 있으면 건너뜁니다.
 * 적재가 실패해도 서버는 계속 뜨고, 실패 내용은 로그와 tour_sync_logs에 남습니다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "masil.tour-api.initial-load", havingValue = "true")
public class TourInitialLoadRunner implements ApplicationRunner {
    private final TourInitialLoadService initialLoad;

    @Override
    public void run(ApplicationArguments args) {
        log.info("TourAPI initial load requested.");
        try {
            initialLoad.loadIfNotDone();
        } catch (RuntimeException ex) {
            log.error("TourAPI initial load failed: {}", ex.getMessage());
        }
    }
}
