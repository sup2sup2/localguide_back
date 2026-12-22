package com.masil.chat.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.masil.chat.dto.ChatSummaryText;

class ChatSummaryCacheTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 22, 10, 0);
    private final ChatSummaryCache cache = new ChatSummaryCache(2);

    @Test
    void keepsOnlyTheLastSummaryOfEachRoom() {
        cache.put(1, "대화", text("처음"), NOW);
        assertThat(cache.get(1, "대화").orElseThrow().getText().getSummary()).isEqualTo("처음");
        assertThat(cache.get(1, "대화 더")).isEmpty();
        assertThat(cache.get(2, "대화")).isEmpty();

        cache.put(1, "대화 더", text("다음"), NOW);
        assertThat(cache.get(1, "대화")).isEmpty();
        assertThat(cache.get(1, "대화 더")).isPresent();
    }

    @Test
    void dropsTheRoomUnusedForTheLongestTime() {
        cache.put(1, "대화", text("1"), NOW);
        cache.put(2, "대화", text("2"), NOW);
        cache.get(1, "대화");
        cache.put(3, "대화", text("3"), NOW);
        assertThat(cache.get(1, "대화")).isPresent();
        assertThat(cache.get(2, "대화")).isEmpty();
        assertThat(cache.get(3, "대화")).isPresent();
    }

    private static ChatSummaryText text(String summary) {
        return new ChatSummaryText(summary, List.of(), List.of());
    }
}
