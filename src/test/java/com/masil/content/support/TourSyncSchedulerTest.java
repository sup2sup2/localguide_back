package com.masil.content.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.support.SimpleTriggerContext;

import com.masil.content.service.TourSyncService;

class TourSyncSchedulerTest {
    private final TourSyncService tourSync = mock(TourSyncService.class);
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(TourSyncSchedulingConfig.class, TourSyncScheduler.class)
            .withBean(TourSyncService.class, () -> tourSync).withBean(Injected.class);

    static class Injected {
        @Autowired(required = false)
        TaskScheduler scheduler;
    }

    @Test
    void runsAtThreeInKoreanTimeOnItsOwnThread() {
        context.run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var tasks = ctx.getBean(ScheduledAnnotationBeanPostProcessor.class).getScheduledTasks();
            assertThat(tasks).hasSize(1);
            CronTask task = (CronTask) tasks.iterator().next().getTask();
            // 2026-12-21 17:59 UTC는 한국 시간 12월 22일 02:59입니다.
            Instant before = Instant.parse("2026-12-21T17:59:00Z");
            assertThat(task.getTrigger().nextExecution(new SimpleTriggerContext(before, before, before)))
                    .isEqualTo(Instant.parse("2026-12-21T18:00:00Z"));
            // 채팅처럼 TaskScheduler를 타입으로 찾는 곳에는 보이지 않습니다.
            assertThat(ctx.getBean(Injected.class).scheduler).isNull();
        });
    }

    @Test
    void canBeTurnedOff() {
        context.withPropertyValues("masil.tour-api.sync-cron=-").run(ctx -> assertThat(
                ctx.getBean(ScheduledAnnotationBeanPostProcessor.class).getScheduledTasks()).isEmpty());
    }

    @Test
    void failureDoesNotEscapeTheScheduler() {
        when(tourSync.sync(TourSyncService.SCHEDULED)).thenThrow(new IllegalStateException("실패"));

        assertThatCode(() -> new TourSyncScheduler(tourSync).syncDaily()).doesNotThrowAnyException();

        verify(tourSync).sync(TourSyncService.SCHEDULED);
    }
}
