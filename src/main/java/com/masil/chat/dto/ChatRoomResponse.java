package com.masil.chat.dto;

import java.time.LocalDateTime;

import com.masil.chat.domain.ChatDisplay;
import com.masil.chat.domain.ChatRoomType;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 한 회원 기준의 채팅방 요약입니다. 채팅 목록, 1:1 방 생성, 읽음 갱신 응답과
 * {@code /sub/users/{userId}/chat-updates} 실시간 갱신에 같은 모양으로 씁니다.
 * otherUser는 DIRECT 방에서만 있고, lastMessage는 메시지가 없으면 null입니다.
 */
@Getter
@AllArgsConstructor
public class ChatRoomResponse {
    private final String roomId;
    private final String roomType;
    private final String title;
    private final String recruitId;
    /** 연결된 모집 글의 현재 제목입니다. 모집 글이 없거나 지워졌으면 null이고, 1:1 방에서 문의한 모집을 구분할 때 씁니다. */
    private final String recruitTitle;
    private final boolean readOnly;
    private final ChatUserResponse otherUser;
    private final ChatLastMessageResponse lastMessage;
    /** 마지막 메시지 시각입니다. 메시지가 없으면 방을 만든 시각입니다. */
    private final LocalDateTime lastMessageAt;
    private final String lastReadMessageId;
    private final long unreadCount;

    public static ChatRoomResponse from(ChatRoomRow row) {
        ChatUserResponse other = null;
        if (row.getRoomType() == ChatRoomType.DIRECT) {
            other = row.getOtherUserId() == null
                    ? new ChatUserResponse(null, ChatDisplay.WITHDRAWN_USER)
                    : new ChatUserResponse(Long.toString(row.getOtherUserId()), row.getOtherNickname());
        }
        ChatLastMessageResponse last = null;
        if (row.getLastMessageId() != null) {
            last = new ChatLastMessageResponse(Long.toString(row.getLastMessageId()),
                    ChatDisplay.messageType(row.getLastMessageType()),
                    ChatDisplay.preview(row.getLastMessageType(), row.getLastContent()),
                    toId(row.getLastSenderId()),
                    ChatDisplay.senderNickname(row.getLastMessageType(), row.getLastSenderId(),
                            row.getLastSenderNickname()),
                    row.getLastMessageAt());
        }
        return new ChatRoomResponse(Long.toString(row.getRoomId()), row.getRoomType().name(), row.getTitle(),
                toId(row.getRecruitId()), row.getRecruitTitle(), row.isReadOnly(), other, last,
                last == null ? row.getCreatedAt() : row.getLastMessageAt(), toId(row.getLastReadMessageId()),
                row.getUnreadCount());
    }

    private static String toId(Long id) {
        return id == null ? null : Long.toString(id);
    }
}
