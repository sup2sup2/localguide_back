package com.masil.chat.dto;

import java.time.LocalDateTime;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 채팅 목록에 보여 줄 마지막 메시지입니다. preview는 IMAGE·FILE이면 안내 문구입니다. */
@Getter
@AllArgsConstructor
public class ChatLastMessageResponse {
    private final String messageId;
    private final String messageType;
    private final String preview;
    private final String senderId;
    private final String senderNickname;
    private final LocalDateTime createdAt;
}
