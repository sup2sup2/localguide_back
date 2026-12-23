package com.masil.course.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

class AiUsageLimitTest {
    private LocalDate today = LocalDate.of(2026, 12, 22);
    private final AiUsageLimit limit = new AiUsageLimit(2, 4, 2, 1, () -> today);

    @Test
    void countsRequestsSentToTheAiPerUserAndDay() {
        analyze("1", true);
        analyze("1", false);
        analyze("1", true);
        assertThat(limit.tryStart("1")).isFalse();
        analyze("2", true);

        today = today.plusDays(1);
        analyze("1", true);
    }

    @Test
    void oneUserCanRunSeveralAtOnceWhenAllowed() {
        AiUsageLimit several = new AiUsageLimit(3, 10, 4, 2, () -> today);
        assertThat(several.tryStart("1")).isTrue();
        assertThat(several.tryStart("1")).isTrue();
        assertThat(several.tryStart("1")).isFalse();
        several.finish("1", true);
        // 끝난 1번과 진행 중인 1번을 합쳐 셉니다.
        assertThat(several.tryStart("1")).isTrue();
        several.finish("1", true);
        assertThat(several.tryStart("1")).isFalse();
        assertThat(several.tryStart("2")).isTrue();
    }

    @Test
    void theWholeServerHasADailyLimitToo() {
        analyze("1", true);
        analyze("2", true);
        analyze("3", true);
        analyze("3", false);
        // 하나 남았을 때 두 회원이 함께 시작하지 못합니다.
        assertThat(limit.tryStart("4")).isTrue();
        assertThat(limit.tryStart("5")).isFalse();
        limit.finish("4", true);
        assertThat(limit.tryStart("5")).isFalse();

        today = today.plusDays(1);
        analyze("5", true);
    }

    @Test
    void oneAtATimePerUserAndAFewInTotal() {
        assertThat(limit.tryStart("1")).isTrue();
        assertThat(limit.tryStart("1")).isFalse();
        assertThat(limit.tryStart("2")).isTrue();
        assertThat(limit.tryStart("3")).isFalse();
        limit.finish("2", true);
        assertThat(limit.tryStart("3")).isTrue();
    }

    private void analyze(String memberKey, boolean sent) {
        assertThat(limit.tryStart(memberKey)).isTrue();
        limit.finish(memberKey, sent);
    }
}
