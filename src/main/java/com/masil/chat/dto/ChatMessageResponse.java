package com.masil.chat.dto;

import java.time.LocalDateTime;

import com.masil.chat.domain.ChatDisplay;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 채팅 메시지입니다. 이력 조회 응답과 {@code /sub/chat/rooms/{roomId}} 실시간 메시지에 같은 모양으로 씁니다.
 * 보낸 회원이 탈퇴했으면 senderId는 null, senderNickname은 "탈퇴한 회원"이고, SYSTEM 메시지는 둘 다 null입니다.
 * 나가기 안내(LEAVE)도 messageType을 SYSTEM으로 내보냅니다.
 * file은 첨부가 없거나 파일 행이 지워졌으면 null입니다.
 */
@Getter
@AllArgsConstructor
public class ChatMessageResponse {
    private final String messageId;
    private final String roomId;
    private final String senderId;
    private final String senderNickname;
    private final String messageType;
    private final String content;
    private final ChatFileResponse file;
    private final LocalDateTime createdAt;

    public static ChatMessageResponse from(ChatMessageRow row) {
        ChatFileResponse file = row.getFileId() == null ? null
                : new ChatFileResponse(Long.toString(row.getFileId()), row.getFileOriginalName(),
                        row.getFileContentType(), row.getFileSize() == null ? 0L : row.getFileSize());
        return new ChatMessageResponse(Long.toString(row.getMessageId()), Long.toString(row.getRoomId()),
                row.getSenderId() == null ? null : Long.toString(row.getSenderId()),
                ChatDisplay.senderNickname(row.getMessageType(), row.getSenderId(), row.getSenderNickname()),
                ChatDisplay.messageType(row.getMessageType()), row.getContent(), file, row.getCreatedAt());
    }
}
