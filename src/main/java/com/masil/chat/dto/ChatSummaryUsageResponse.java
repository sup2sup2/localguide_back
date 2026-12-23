package com.masil.chat.dto;

import com.masil.chat.domain.ChatSummaryStatus;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 오늘 대화 요약을 몇 번 더 만들 수 있는지입니다. dailyLimit은 회원마다 하루에 만들 수 있는 횟수, remaining은 내게 남은 횟수입니다.
 * 서버 전체의 횟수는 숫자로 알리지 않고 status(SERVER_LIMIT)로만 알립니다.
 * status가 AVAILABLE이 아니어도 대화가 그대로면 앞서 만든 요약은 볼 수 있습니다.
 */
@Getter
@AllArgsConstructor
public class ChatSummaryUsageResponse {
    private final int dailyLimit;
    private final int remaining;
    private final ChatSummaryStatus status;
}
