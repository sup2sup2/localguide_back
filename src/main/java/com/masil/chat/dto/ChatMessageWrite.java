package com.masil.chat.dto;

import com.masil.chat.domain.ChatMessageType;

import lombok.Builder;
import lombok.Getter;

/** chat_messages 저장 값입니다. 넣은 뒤 MyBatis가 messageId를 채웁니다. SYSTEM 메시지는 senderId가 null입니다. */
@Getter
@Builder
public class ChatMessageWrite {
    private Long messageId;
    private final long roomId;
    private final Long senderId;
    private final ChatMessageType messageType;
    private final String content;
    private final Long fileId;
}
