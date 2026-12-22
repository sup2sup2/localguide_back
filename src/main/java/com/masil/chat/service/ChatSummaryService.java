package com.masil.chat.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.springframework.stereotype.Service;

import com.masil.chat.client.ChatSummaryClient;
import com.masil.chat.dao.ChatMessageDao;
import com.masil.chat.domain.ChatMessageType;
import com.masil.chat.dto.ChatMessageRow;
import com.masil.chat.dto.ChatSummaryResponse;
import com.masil.chat.dto.ChatSummaryText;
import com.masil.chat.support.ChatSummaryCache;
import com.masil.chat.support.ChatSummaryLimit;
import com.masil.chat.support.ChatTranscript;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import lombok.RequiredArgsConstructor;

/**
 * 채팅방의 최근 대화를 AI로 요약합니다(F701). 요청한 참여자에게만 돌려주고 DB에 저장하지 않습니다.
 * AI의 답을 기다리는 동안 DB 커넥션을 잡지 않도록 {@code @Transactional}을 붙이지 않습니다.
 */
@Service
@RequiredArgsConstructor
public class ChatSummaryService {
    static final int MAX_MESSAGES = 300;
    static final int DAILY_PER_USER = 10;
    static final int DAILY_TOTAL = 100;
    private static final int MAX_RUNNING = 3;
    private static final int MAX_CACHED_ROOMS = 200;
    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    private final ChatMessageDao messages;
    private final ChatRoomSupport support;
    private final ChatSummaryClient client;
    private final ChatSummaryLimit limit =
            new ChatSummaryLimit(DAILY_PER_USER, DAILY_TOTAL, MAX_RUNNING, () -> LocalDate.now(ZONE));
    private final ChatSummaryCache cache = new ChatSummaryCache(MAX_CACHED_ROOMS);

    /**
     * 방이 없거나 참여자가 아니면 404 NOT_FOUND, 횟수를 넘었거나 이미 요약 중이면 429 CHAT_SUMMARY_LIMITED,
     * AI를 쓸 수 없으면 503 CHAT_SUMMARY_UNAVAILABLE입니다. 대화가 그대로면 앞서 만든 요약을 다시 씁니다.
     */
    public ChatSummaryResponse summarize(long userId, long roomId) {
        support.requireParticipant(roomId, userId);
        List<ChatMessageRow> latest = messages.findLatestForSummary(roomId, MAX_MESSAGES + 1);
        boolean hasOlder = latest.size() > MAX_MESSAGES;
        List<ChatMessageRow> rows = latest.stream().limit(MAX_MESSAGES).toList().reversed();
        if (rows.stream().noneMatch(row -> row.getMessageType() == ChatMessageType.TEXT)) {
            return new ChatSummaryResponse(null, List.of(), List.of(), 0, hasOlder, now());
        }
        ChatTranscript transcript = new ChatTranscript(rows);
        ChatSummaryCache.CachedSummary summary = cache.get(roomId, transcript.getText())
                .orElseGet(() -> create(userId, roomId, transcript.getText()));
        ChatSummaryText text = summary.getText();
        return new ChatSummaryResponse(transcript.restoreNames(text.getSummary()),
                text.getDecisions().stream().map(transcript::restoreNames).toList(),
                text.getOpenQuestions().stream().map(transcript::restoreNames).toList(),
                rows.size(), hasOlder, summary.getCreatedAt());
    }

    private ChatSummaryCache.CachedSummary create(long userId, long roomId, String transcript) {
        if (!client.isConfigured()) {
            throw new BusinessException(ErrorCode.CHAT_SUMMARY_UNAVAILABLE);
        }
        if (!limit.tryStart(userId)) {
            throw new BusinessException(ErrorCode.CHAT_SUMMARY_LIMITED);
        }
        ChatSummaryCache.CachedSummary summary;
        try {
            summary = cache.put(roomId, transcript, client.summarize(transcript), now());
        } finally {
            limit.finish(userId);
        }
        // 답을 기다리는 동안 방을 나갔으면 보여 주지 않습니다.
        support.requireParticipant(roomId, userId);
        return summary;
    }

    /** 메시지 시각(DATETIME)처럼 초까지만 남깁니다. */
    private static LocalDateTime now() {
        return LocalDateTime.now(ZONE).truncatedTo(ChronoUnit.SECONDS);
    }
}
