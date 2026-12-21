package com.masil.chat.dto;

import java.time.LocalDateTime;

import com.masil.chat.domain.ChatMessageType;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 메시지와 보낸 회원 닉네임, 첨부 파일 메타데이터를 함께 읽은 결과입니다. */
@Getter
@NoArgsConstructor
public class ChatMessageRow {
    private Long messageId;
    private Long roomId;
    private Long senderId;
    private String senderNickname;
    private ChatMessageType messageType;
    private String content;
    private Long fileId;
    private String fileOriginalName;
    private String fileContentType;
    private Long fileSize;
    private LocalDateTime createdAt;
}
