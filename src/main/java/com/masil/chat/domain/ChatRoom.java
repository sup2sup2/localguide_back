package com.masil.chat.domain;

import java.time.LocalDateTime;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** chat_rooms 한 행입니다. readOnly는 is_read_only 컬럼입니다. */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class ChatRoom {
    private Long roomId;
    private ChatRoomType roomType;
    private Long recruitId;
    private String title;
    /** 같은 방을 두 번 만들지 않도록 하는 고유 키입니다. {@link ChatRoomKeys} 참고. */
    private String roomKey;
    /** DIRECT 방의 두 회원 ID(작은 쪽·큰 쪽)입니다. 탈퇴한 회원의 ID도 남습니다. GROUP 방은 null입니다. */
    private Long userLowId;
    private Long userHighId;
    /** 이 방의 마지막 메시지 ID입니다. 메시지가 없으면 null입니다. 방 행을 잠근 채 읽어야 최신 값입니다. */
    private Long lastMessageId;
    private boolean readOnly;
    private LocalDateTime createdAt;

    /** DIRECT 방에서 userId가 아닌 쪽 회원 ID입니다. GROUP 방이거나 userId가 두 회원이 아니면 null입니다. */
    public Long otherDirectUserId(long userId) {
        if (roomType != ChatRoomType.DIRECT) {
            return null;
        }
        if (userLowId != null && userLowId == userId) {
            return userHighId;
        }
        if (userHighId != null && userHighId == userId) {
            return userLowId;
        }
        return null;
    }
}
