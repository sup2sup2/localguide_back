package com.masil.course.support;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.LongSupplier;

import lombok.AllArgsConstructor;

/**
 * TMAP 경로 결과를 서버 메모리에 잠깐 보관합니다. 무료 호출 한도(최적화 하루 50건, 경로 100건)를 아끼려는 것입니다.
 * 개수가 넘치면 가장 오래 안 쓴 것부터 버립니다. 서버를 다시 켜면 비워집니다.
 */
public class RouteCache {
    private final long ttlNanos;
    private final LongSupplier nanoTime;
    private final Map<String, CachedRoute> entries;

    public RouteCache(Duration ttl, int maxEntries, LongSupplier nanoTime) {
        this.ttlNanos = ttl.toNanos();
        this.nanoTime = nanoTime;
        this.entries = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, CachedRoute> eldest) {
                return size() > maxEntries;
            }
        };
    }

    public synchronized <T> Optional<T> get(String key, Class<T> type) {
        CachedRoute entry = entries.get(key);
        if (entry == null) {
            return Optional.empty();
        }
        if (nanoTime.getAsLong() - entry.savedAt >= ttlNanos) {
            entries.remove(key);
            return Optional.empty();
        }
        return Optional.of(type.cast(entry.value));
    }

    public synchronized void put(String key, Object value) {
        entries.put(key, new CachedRoute(value, nanoTime.getAsLong()));
    }

    /** 이름을 Entry로 하면 JDK 25에서 LinkedHashMap 안의 Map.Entry로 해석되어 컴파일되지 않습니다. */
    @AllArgsConstructor
    private static class CachedRoute {
        private final Object value;
        private final long savedAt;
    }
}
