package com.masil.chat.dto;

import java.time.LocalDateTime;

import com.masil.chat.domain.ChatMessageType;
import com.masil.chat.domain.ChatRoomType;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 한 참여자(viewerId) 기준의 채팅방 요약 조회 결과입니다. */
@Getter
@NoArgsConstructor
public class ChatRoomRow {
    private Long roomId;
    private ChatRoomType roomType;
    private Long recruitId;
    private String recruitTitle;
    private String title;
    private boolean readOnly;
    private LocalDateTime createdAt;
    private Long viewerId;
    private Long lastReadMessageId;
    private Long otherUserId;
    private String otherNickname;
    private Long lastMessageId;
    private ChatMessageType lastMessageType;
    private String lastContent;
    private Long lastSenderId;
    private String lastSenderNickname;
    private LocalDateTime lastMessageAt;
    private long unreadCount;
}
