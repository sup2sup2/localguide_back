package com.masil.chat.dto;

import java.util.Map;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 커밋 뒤에 보낼 실시간 메시지입니다. 트랜잭션 안에서 보낼 내용을 다 만들어 두고,
 * 커밋된 뒤에만 {@code ChatBroadcaster}가 그대로 보냅니다(롤백되면 보내지 않음).
 * message가 있으면 {@code /sub/chat/rooms/{roomId}}로, roomUpdates는 회원마다
 * {@code /sub/users/{userId}/chat-updates}로 보냅니다.
 */
@Getter
@AllArgsConstructor
public class ChatBroadcastEvent {
    private final long roomId;
    private final ChatMessageResponse message;
    /** 회원 ID → 그 회원 기준의 방 요약 */
    private final Map<Long, ChatRoomResponse> roomUpdates;
}
