package com.masil.chat.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

class ChatSummaryLimitTest {
    private LocalDate today = LocalDate.of(2026, 12, 22);
    private final ChatSummaryLimit limit = new ChatSummaryLimit(2, 4, 2, () -> today);

    @Test
    void eachUserHasADailyLimit() {
        summarize(1);
        summarize(1);
        assertThat(limit.tryStart(1)).isFalse();
        summarize(2);

        today = today.plusDays(1);
        summarize(1);
    }

    @Test
    void theWholeServerHasADailyLimitToo() {
        summarize(1);
        summarize(2);
        summarize(3);
        // 하나 남았을 때 두 회원이 함께 시작하지 못합니다.
        assertThat(limit.tryStart(4)).isTrue();
        assertThat(limit.tryStart(5)).isFalse();
        limit.finish(4);
        assertThat(limit.tryStart(5)).isFalse();

        today = today.plusDays(1);
        summarize(5);
    }

    @Test
    void oneAtATimePerUserAndAFewInTotal() {
        assertThat(limit.tryStart(1)).isTrue();
        assertThat(limit.tryStart(1)).isFalse();
        assertThat(limit.tryStart(2)).isTrue();
        assertThat(limit.tryStart(3)).isFalse();
        limit.finish(2);
        assertThat(limit.tryStart(3)).isTrue();
    }

    private void summarize(long userId) {
        assertThat(limit.tryStart(userId)).isTrue();
        limit.finish(userId);
    }
}
