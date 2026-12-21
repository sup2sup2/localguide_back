package com.masil.chat.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * STOMP {@code SEND /pub/chat/messages} 본문입니다.
 * messageType은 TEXT·IMAGE·FILE만 받습니다. TEXT는 content, IMAGE·FILE은 fileId가 필요합니다.
 */
@Getter
@NoArgsConstructor
public class ChatMessageSendRequest {
    private Long roomId;
    private String messageType;
    private String content;
    private Long fileId;
}
