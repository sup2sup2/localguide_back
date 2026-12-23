package com.masil.chat.support;

import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.masil.chat.domain.ChatDisplay;
import com.masil.chat.domain.ChatMessageType;
import com.masil.chat.dto.ChatMessageRow;

import lombok.Getter;

/**
 * AI에 보낼 대화 자료입니다. 닉네임 대신 처음 나온 순서로 붙인 별칭("참여자1")을 쓰고, 첨부는 종류만 적습니다.
 * AI의 답에 나온 별칭은 {@link #restoreNames}로 지금 닉네임으로 되돌립니다.
 */
public class ChatTranscript {
    private static final String ALIAS = "참여자";
    /** 숫자를 끝까지 읽어 "참여자10"을 "참여자1"로 보지 않습니다. "참여자3명"은 사람 수이므로 뺍니다. */
    private static final Pattern ALIAS_PATTERN = Pattern.compile(ALIAS + "(\\d++)(?!명)");
    private static final Pattern TYPED_ALIAS = Pattern.compile(ALIAS + "(?=\\d)");
    private static final Pattern LINE_BREAKS = Pattern.compile("[\\p{Cc}\\p{Zl}\\p{Zp}\\s]+");
    /** "내일", "토요일" 같은 말을 풀 수 있도록 요일까지 적습니다. */
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd(E) HH:mm", Locale.KOREAN);
    /** "[2026-12-21(월) 10:00] "의 길이입니다. */
    private static final int TIME_LENGTH = 22;

    private final Map<String, String> nicknames = new HashMap<>();
    @Getter
    private final String text;
    /** 자료에 넣은 메시지 수입니다. */
    @Getter
    private final int messageCount;

    /**
     * rows는 오래된 메시지부터입니다. 자료가 maxLength자(String.length)를 넘으면 오래된 메시지부터 뺍니다.
     * 길이에는 시각, 별칭, 줄바꿈도 들어갑니다. 메시지는 가운데를 자르지 않습니다.
     */
    public ChatTranscript(List<ChatMessageRow> rows, int maxLength) {
        List<String> contents = rows.stream().map(ChatTranscript::content).toList();
        int first = 0;
        while (first < rows.size() && length(rows, contents, first) > maxLength) {
            first++;
        }
        messageCount = rows.size() - first;
        Map<Long, String> aliases = new HashMap<>();
        StringBuilder lines = new StringBuilder();
        for (int i = first; i < rows.size(); i++) {
            ChatMessageRow row = rows.get(i);
            String sender = sender(row, aliases);
            if (row.getSenderId() != null) {
                nicknames.put(sender, ChatDisplay.senderNickname(row.getMessageType(), row.getSenderId(),
                        row.getSenderNickname()));
            }
            lines.append(prefix(row, sender)).append(contents.get(i)).append('\n');
        }
        text = lines.toString();
    }

    /** first번째 메시지부터 넣었을 때의 길이입니다. 앞을 빼면 별칭의 번호가 바뀌므로 처음부터 다시 셉니다. */
    private static int length(List<ChatMessageRow> rows, List<String> contents, int first) {
        Map<Long, String> aliases = new HashMap<>();
        int length = 0;
        for (int i = first; i < rows.size(); i++) {
            length += TIME_LENGTH + sender(rows.get(i), aliases).length() + ": ".length() + contents.get(i).length() + 1;
        }
        return length;
    }

    private static String sender(ChatMessageRow row, Map<Long, String> aliases) {
        return row.getSenderId() == null ? ChatDisplay.WITHDRAWN_USER
                : aliases.computeIfAbsent(row.getSenderId(), id -> ALIAS + (aliases.size() + 1));
    }

    private static String prefix(ChatMessageRow row, String sender) {
        return "[" + TIME.format(row.getCreatedAt()) + "] " + sender + ": ";
    }

    /** 별칭을 한 번에 닉네임으로 바꿉니다. 대화에 없는 번호는 그대로 둡니다. */
    public String restoreNames(String answer) {
        return ALIAS_PATTERN.matcher(answer).replaceAll(match ->
                Matcher.quoteReplacement(nicknames.getOrDefault(ALIAS + match.group(1), match.group())));
    }

    /**
     * 메시지 안의 줄바꿈으로 다른 사람의 말처럼 꾸밀 수 없도록 메시지 하나를 한 줄로 적습니다.
     * 회원이 직접 쓴 "참여자2"는 별칭으로 읽혀 남의 닉네임으로 바뀌지 않게 띄어 씁니다.
     */
    private static String content(ChatMessageRow row) {
        if (row.getMessageType() == ChatMessageType.IMAGE) {
            return "[사진]";
        }
        if (row.getMessageType() == ChatMessageType.FILE) {
            return "[파일]";
        }
        String line = LINE_BREAKS.matcher(row.getContent()).replaceAll(" ").strip();
        return TYPED_ALIAS.matcher(line).replaceAll(ALIAS + " ");
    }
}
