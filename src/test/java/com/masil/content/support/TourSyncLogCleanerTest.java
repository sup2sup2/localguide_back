package com.masil.content.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.support.GenericApplicationContext;

import com.masil.content.dao.TourSyncLogDao;

class TourSyncLogCleanerTest {
    private final TourSyncLogDao syncLogs = mock(TourSyncLogDao.class);

    @Test
    void closesOnlyLogsWrittenBeforeThisServerStarted() {
        when(syncLogs.findLastId()).thenReturn(7L);
        // 정리하기 전에 정기 실행이나 수동 실행이 먼저 시작해 8번 이력을 넣은 상황입니다.
        ApplicationListener<ContextRefreshedEvent> earlySync = event -> when(syncLogs.findLastId()).thenReturn(8L);

        start(earlySync).close();

        verify(syncLogs).failUnfinished(7L, TourSyncLogCleaner.INTERRUPTED);
    }

    /** 최초 적재(ApplicationRunner)는 정리한 뒤에 시작합니다. */
    @Test
    void closesBeforeTheInitialLoadRuns() {
        when(syncLogs.findLastId()).thenReturn(7L);
        ApplicationRunner initialLoad = args -> verify(syncLogs).failUnfinished(7L, TourSyncLogCleaner.INTERRUPTED);

        start(initialLoad).close();
    }

    @Test
    void serverStartsEvenIfTheDatabaseFails() {
        when(syncLogs.findLastId()).thenReturn(7L);
        when(syncLogs.failUnfinished(anyLong(), anyString())).thenThrow(new IllegalStateException("db down"));
        try (var context = start(null)) {
            assertThat(context.isActive()).isTrue();
        }
        verify(syncLogs).failUnfinished(anyLong(), anyString());
    }

    @Test
    void closesNothingIfTheLastLogIsUnknown() {
        when(syncLogs.findLastId()).thenThrow(new IllegalStateException("db down"));
        try (var context = start(null)) {
            assertThat(context.isActive()).isTrue();
        }
        verify(syncLogs, never()).failUnfinished(anyLong(), anyString());
    }

    private ConfigurableApplicationContext start(Object extra) {
        return new SpringApplicationBuilder(TourSyncLogCleaner.class).web(WebApplicationType.NONE)
                .initializers(context -> {
                    var beans = ((GenericApplicationContext) context).getBeanFactory();
                    beans.registerSingleton("syncLogs", syncLogs);
                    if (extra != null) {
                        beans.registerSingleton("extra", extra);
                    }
                }).run();
    }
}
