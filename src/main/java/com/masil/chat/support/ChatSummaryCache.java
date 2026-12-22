package com.masil.chat.support;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import com.masil.chat.dto.ChatSummaryText;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 방마다 마지막 요약 하나를 서버 메모리에만 보관합니다. 방 수가 넘치면 가장 오래 안 쓴 것부터 버립니다.
 * 요약은 별칭 상태로 두고, 대화 자료는 원문 대신 해시만 남겨 같은 자료인지 비교합니다.
 */
public class ChatSummaryCache {
    private final Map<Long, CachedSummary> entries;

    public ChatSummaryCache(int maxRooms) {
        entries = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Long, CachedSummary> eldest) {
                return size() > maxRooms;
            }
        };
    }

    /** AI에 보낼 대화 자료가 마지막 요약 때와 같을 때만 돌려줍니다. */
    public synchronized Optional<CachedSummary> get(long roomId, String transcript) {
        return Optional.ofNullable(entries.get(roomId)).filter(entry -> entry.hash.equals(hash(transcript)));
    }

    public synchronized CachedSummary put(long roomId, String transcript, ChatSummaryText text,
                                          LocalDateTime createdAt) {
        CachedSummary entry = new CachedSummary(hash(transcript), text, createdAt);
        entries.put(roomId, entry);
        return entry;
    }

    private static String hash(String transcript) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(transcript.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Getter
    @AllArgsConstructor
    public static class CachedSummary {
        private final String hash;
        private final ChatSummaryText text;
        private final LocalDateTime createdAt;
    }
}
