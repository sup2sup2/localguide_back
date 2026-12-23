package com.masil.file.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;

class FileCleanupSchedulerTest {
    private final FileCleanupService cleanup = mock(FileCleanupService.class);
    private final FileCleanupScheduler scheduler = new FileCleanupScheduler(cleanup);

    @Test
    void failureIsOnlyLoggedSoTheNextRunStillHappens() {
        when(cleanup.retryPendingDeletes()).thenThrow(new IllegalStateException("db down")).thenReturn(3);

        assertThatCode(scheduler::retryPendingDeletes).doesNotThrowAnyException();
        assertThatCode(scheduler::retryPendingDeletes).doesNotThrowAnyException();

        verify(cleanup, times(2)).retryPendingDeletes();
    }

    @Test
    void abandonedCleanupFailureIsOnlyLoggedAndItRunsEveryHour() throws Exception {
        when(cleanup.purgeAbandoned()).thenThrow(new IllegalStateException("db down")).thenReturn(3);

        assertThatCode(scheduler::purgeAbandoned).doesNotThrowAnyException();
        assertThatCode(scheduler::purgeAbandoned).doesNotThrowAnyException();

        Scheduled schedule = FileCleanupScheduler.class.getMethod("purgeAbandoned").getAnnotation(Scheduled.class);
        assertThat(schedule.scheduler()).isEqualTo(FileSchedulingConfig.SCHEDULER);
        assertThat(schedule.fixedDelay()).isEqualTo(3_600_000);
    }

    @Test
    void runsOnItsOwnThreadSomeMinutesAfterStartup() throws Exception {
        Scheduled schedule = FileCleanupScheduler.class.getMethod("retryPendingDeletes").getAnnotation(Scheduled.class);

        assertThat(schedule.scheduler()).isEqualTo(FileSchedulingConfig.SCHEDULER);
        assertThat(schedule.initialDelay()).isEqualTo(300_000);
        assertThat(schedule.fixedDelay()).isEqualTo(600_000);
    }
}
