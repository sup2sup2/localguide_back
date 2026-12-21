package com.masil.chat.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 마지막으로 읽은 메시지 위치 갱신 요청입니다. */
@Getter
@NoArgsConstructor
public class ChatReadRequest {
    private Long lastReadMessageId;
}
