package com.masil.chat.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import com.masil.chat.domain.ChatSummaryStatus;
import com.masil.chat.dto.ChatSummaryUsageResponse;

class ChatSummaryLimitTest {
    private LocalDate today = LocalDate.of(2026, 12, 22);
    private final ChatSummaryLimit limit = new ChatSummaryLimit(2, 4, 2, () -> today);

    @Test
    void eachUserHasADailyLimit() {
        summarize("1");
        summarize("1");
        assertThat(limit.tryStart("1")).isFalse();
        summarize("2");

        today = today.plusDays(1);
        summarize("1");
    }

    @Test
    void theWholeServerHasADailyLimitToo() {
        summarize("1");
        summarize("2");
        summarize("3");
        // 하나 남았을 때 두 회원이 함께 시작하지 못합니다.
        assertThat(limit.tryStart("4")).isTrue();
        assertThat(limit.tryStart("5")).isFalse();
        limit.finish("4");
        assertThat(limit.tryStart("5")).isFalse();

        today = today.plusDays(1);
        summarize("5");
    }

    @Test
    void oneAtATimePerUserAndAFewInTotal() {
        assertThat(limit.tryStart("1")).isTrue();
        assertThat(limit.tryStart("1")).isFalse();
        assertThat(limit.tryStart("2")).isTrue();
        assertThat(limit.tryStart("3")).isFalse();
        limit.finish("2");
        assertThat(limit.tryStart("3")).isTrue();
    }

    @Test
    void usageTellsWhatIsLeftWithoutCounting() {
        for (int i = 0; i < 5; i++) {
            assertUsage("1", 2, ChatSummaryStatus.AVAILABLE);
        }
        summarize("1");
        assertUsage("1", 1, ChatSummaryStatus.AVAILABLE);
        assertUsage("2", 2, ChatSummaryStatus.AVAILABLE);
        summarize("1");
        assertUsage("1", 0, ChatSummaryStatus.USER_LIMIT);
        assertUsage("2", 2, ChatSummaryStatus.AVAILABLE);

        // 서버 전체가 차도 내 남은 횟수는 그대로이고, 내 횟수를 다 썼으면 그 이유를 먼저 알립니다.
        summarize("2");
        summarize("3");
        assertUsage("2", 1, ChatSummaryStatus.SERVER_LIMIT);
        assertUsage("4", 2, ChatSummaryStatus.SERVER_LIMIT);
        assertUsage("1", 0, ChatSummaryStatus.USER_LIMIT);
    }

    /** 요약을 만들기 전에 조회부터 해도 어제 횟수가 남아 있지 않습니다. */
    @Test
    void theFirstUsageOfANewDayStartsOver() {
        summarize("1");
        summarize("1");
        summarize("2");
        summarize("2");
        assertUsage("3", 2, ChatSummaryStatus.SERVER_LIMIT);

        today = today.plusDays(1);
        assertUsage("1", 2, ChatSummaryStatus.AVAILABLE);
        assertUsage("3", 2, ChatSummaryStatus.AVAILABLE);
    }

    /** 자정 전에 시작한 요약은 자정이 지나도 끝날 때까지 진행 중이고, 새 날의 횟수에는 넣지 않습니다. */
    @Test
    void aSummaryRunningOverMidnightCountsForTheDayItStarted() {
        assertThat(limit.tryStart("1")).isTrue();
        today = today.plusDays(1);
        assertUsage("1", 2, ChatSummaryStatus.BUSY);
        limit.finish("1");
        assertUsage("1", 2, ChatSummaryStatus.AVAILABLE);
    }

    @Test
    void usageTellsWhenSummariesAreRunning() {
        summarize("1");
        assertThat(limit.tryStart("1")).isTrue();
        // 마지막 횟수로 만드는 중이면 다 썼다고 하지 않습니다. 끝나면 그 요약을 볼 수 있습니다.
        assertUsage("1", 0, ChatSummaryStatus.BUSY);
        assertUsage("2", 2, ChatSummaryStatus.AVAILABLE);
        assertThat(limit.tryStart("2")).isTrue();
        assertUsage("3", 2, ChatSummaryStatus.BUSY);
        limit.finish("1");
        limit.finish("2");
        assertUsage("1", 0, ChatSummaryStatus.USER_LIMIT);
        assertUsage("3", 2, ChatSummaryStatus.AVAILABLE);
    }

    @Test
    void simultaneousRequestsNeverExceedTheLimit() {
        ChatSummaryLimit shared = new ChatSummaryLimit(10, 100, 3, () -> today);
        AtomicInteger started = new AtomicInteger();
        IntStream.range(0, 2000).parallel().forEach(i -> {
            ChatSummaryUsageResponse usage = shared.usage("1");
            assertThat(usage.getRemaining()).isBetween(0, 10);
            if (shared.tryStart("1")) {
                started.incrementAndGet();
                shared.finish("1");
            }
        });
        assertThat(started).hasValue(10);
        assertThat(shared.usage("1").getRemaining()).isZero();
    }

    private void assertUsage(String memberKey, int remaining, ChatSummaryStatus status) {
        ChatSummaryUsageResponse usage = limit.usage(memberKey);
        assertThat(usage.getDailyLimit()).isEqualTo(2);
        assertThat(usage.getRemaining()).isEqualTo(remaining);
        assertThat(usage.getStatus()).isEqualTo(status);
    }

    private void summarize(String memberKey) {
        assertThat(limit.tryStart(memberKey)).isTrue();
        limit.finish(memberKey);
    }
}
