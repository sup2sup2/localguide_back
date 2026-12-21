package com.masil.chat.dto;

import com.masil.chat.domain.ChatRoomType;

import lombok.Builder;
import lombok.Getter;

/** chat_rooms 저장 값입니다. 넣은 뒤 MyBatis가 roomId를 채웁니다. */
@Getter
@Builder
public class ChatRoomWrite {
    private Long roomId;
    private final ChatRoomType roomType;
    private final Long recruitId;
    private final String title;
    private final String roomKey;
    /** DIRECT 방의 두 회원 ID(작은 쪽·큰 쪽)입니다. GROUP 방은 null입니다. */
    private final Long userLowId;
    private final Long userHighId;
}
