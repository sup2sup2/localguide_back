package com.masil.content.support;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.context.event.ApplicationStartedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.masil.content.dao.TourSyncLogDao;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 동기화하다가 서버가 꺼져 RUNNING으로 남은 이력을 서버가 뜰 때 FAILED로 바꿉니다. 서버 한 대를 기준으로 합니다.
 * <p>
 * ApplicationStartedEvent보다 먼저 웹 요청과 정기 실행이 시작되므로, 그 전에 마지막 이력 번호를 적어 두고 그 번호까지만 바꿉니다.
 * 그래서 이 서버가 막 시작한 동기화는 건드리지 않습니다. 포트가 겹쳐 뜨지 못한 서버는 아무것도 바꾸지 않습니다.
 * 실패해도 서버는 계속 뜨고, 다음에 뜰 때 다시 정리합니다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class TourSyncLogCleaner implements SmartInitializingSingleton {
    static final String INTERRUPTED = "중단: 끝나기 전에 서버가 꺼졌거나 결과를 저장하지 못함";

    private final TourSyncLogDao syncLogs;
    /** 이 서버가 뜨기 전의 마지막 이력입니다. 0이면 정리할 것이 없습니다. */
    private long lastIdBeforeStart;

    @Override
    public void afterSingletonsInstantiated() {
        try {
            lastIdBeforeStart = syncLogs.findLastId();
        } catch (RuntimeException ex) {
            log.error("Unfinished tour sync logs will not be closed", ex);
        }
    }

    @EventListener(ApplicationStartedEvent.class)
    void closeUnfinished() {
        if (lastIdBeforeStart == 0) {
            return;
        }
        try {
            int closed = syncLogs.failUnfinished(lastIdBeforeStart, INTERRUPTED);
            if (closed > 0) {
                log.warn("Closed {} tour sync logs left unfinished by the previous run", closed);
            }
        } catch (RuntimeException ex) {
            log.error("Closing unfinished tour sync logs failed", ex);
        }
    }
}
