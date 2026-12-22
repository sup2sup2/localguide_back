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

    private final Map<String, String> nicknames = new HashMap<>();
    @Getter
    private final String text;

    /** rows는 오래된 메시지부터입니다. */
    public ChatTranscript(List<ChatMessageRow> rows) {
        Map<Long, String> aliases = new HashMap<>();
        StringBuilder lines = new StringBuilder();
        for (ChatMessageRow row : rows) {
            String sender = ChatDisplay.WITHDRAWN_USER;
            if (row.getSenderId() != null) {
                sender = aliases.computeIfAbsent(row.getSenderId(), id -> ALIAS + (aliases.size() + 1));
                nicknames.put(sender, ChatDisplay.senderNickname(row.getMessageType(), row.getSenderId(),
                        row.getSenderNickname()));
            }
            lines.append('[').append(TIME.format(row.getCreatedAt())).append("] ").append(sender).append(": ")
                    .append(content(row)).append('\n');
        }
        text = lines.toString();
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
