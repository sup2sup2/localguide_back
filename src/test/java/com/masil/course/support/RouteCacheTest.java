package com.masil.course.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

class RouteCacheTest {
    private final AtomicLong now = new AtomicLong();
    private final RouteCache cache = new RouteCache(Duration.ofMinutes(10), 2, now::get);

    @Test
    void entriesExpireAfterTtl() {
        cache.put("a", "값");
        now.set(Duration.ofMinutes(10).toNanos() - 1);
        assertThat(cache.get("a", String.class)).contains("값");
        now.set(Duration.ofMinutes(10).toNanos());
        assertThat(cache.get("a", String.class)).isEmpty();
    }

    @Test
    void leastRecentlyUsedEntryIsDroppedWhenFull() {
        cache.put("a", "1");
        cache.put("b", "2");
        cache.get("a", String.class);
        cache.put("c", "3");
        assertThat(cache.get("a", String.class)).contains("1");
        assertThat(cache.get("b", String.class)).isEmpty();
        assertThat(cache.get("c", String.class)).contains("3");
    }
}
