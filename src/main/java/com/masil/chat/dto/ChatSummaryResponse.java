package com.masil.chat.dto;

import java.time.LocalDateTime;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 채팅방 대화 요약입니다. 요약할 글이 없으면 summary는 null, 목록은 비어 있고 messageCount는 0입니다.
 * messageCount는 요약에 쓴 메시지 수, hasOlder는 그보다 오래된 메시지가 더 있어 요약에서 빠졌는지입니다.
 * createdAt은 요약을 만든 시각이라, 보관한 결과를 다시 쓰면 요청 시각보다 이릅니다.
 * reused는 대화가 그대로라 앞서 만든 요약을 다시 써서 횟수를 쓰지 않았는지, usage는 이 요청까지 반영한 남은 횟수입니다.
 */
@Getter
@AllArgsConstructor
public class ChatSummaryResponse {
    private final String summary;
    private final List<String> decisions;
    private final List<String> openQuestions;
    private final int messageCount;
    private final boolean hasOlder;
    private final LocalDateTime createdAt;
    private final boolean reused;
    private final ChatSummaryUsageResponse usage;
}
