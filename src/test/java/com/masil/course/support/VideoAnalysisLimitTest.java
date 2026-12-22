package com.masil.course.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

class VideoAnalysisLimitTest {
    private LocalDate today = LocalDate.of(2026, 12, 22);
    private final VideoAnalysisLimit limit = new VideoAnalysisLimit(2, 2, () -> today);

    @Test
    void countsOnlyFinishedAnalysesPerUserAndDay() {
        analyze(1, true);
        analyze(1, false);
        analyze(1, true);
        assertThat(limit.tryStart(1)).isFalse();
        analyze(2, true);

        today = today.plusDays(1);
        analyze(1, true);
    }

    @Test
    void oneAtATimePerUserAndAFewInTotal() {
        assertThat(limit.tryStart(1)).isTrue();
        assertThat(limit.tryStart(1)).isFalse();
        assertThat(limit.tryStart(2)).isTrue();
        assertThat(limit.tryStart(3)).isFalse();
        limit.finish(2, true);
        assertThat(limit.tryStart(3)).isTrue();
    }

    private void analyze(long userId, boolean analyzed) {
        assertThat(limit.tryStart(userId)).isTrue();
        limit.finish(userId, analyzed);
    }
}
