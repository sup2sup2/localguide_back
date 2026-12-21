package com.masil.chat;

import java.time.LocalDateTime;
import java.util.Map;

import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.chat.domain.ChatMessageType;
import com.masil.chat.domain.ChatRoom;
import com.masil.chat.domain.ChatRoomKeys;
import com.masil.chat.domain.ChatRoomType;
import com.masil.chat.dto.ChatMessageRow;
import com.masil.chat.dto.ChatRoomRow;

import tools.jackson.databind.json.JsonMapper;

/** 채팅 단위 테스트에서 쓰는 행·요청 객체입니다. */
public final class ChatFixtures {
    public static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 21, 10, 0);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private ChatFixtures() {
    }

    /** DIRECT 방은 회원 1·2의 방, GROUP 방은 "모임" 방입니다. 메시지는 없습니다. */
    public static ChatRoom room(long roomId, ChatRoomType type, boolean readOnly) {
        return type == ChatRoomType.DIRECT ? directRoom(roomId, 1L, 2L, readOnly, null)
                : groupRoom(roomId, null);
    }

    public static ChatRoom directRoom(long roomId, long userA, long userB, boolean readOnly, Long lastMessageId) {
        return new ChatRoom(roomId, ChatRoomType.DIRECT, null, null, ChatRoomKeys.direct(userA, userB, null),
                Math.min(userA, userB), Math.max(userA, userB), lastMessageId, readOnly, NOW);
    }

    public static ChatRoom groupRoom(long roomId, Long lastMessageId) {
        return new ChatRoom(roomId, ChatRoomType.GROUP, 7L, "모임", ChatRoomKeys.group(7L), null, null,
                lastMessageId, false, NOW);
    }

    public static ChatRoomRow roomRow(long roomId, long viewerId, Map<String, Object> values) {
        ChatRoomRow row = BeanUtils.instantiateClass(ChatRoomRow.class);
        ReflectionTestUtils.setField(row, "roomId", roomId);
        ReflectionTestUtils.setField(row, "roomType", ChatRoomType.DIRECT);
        ReflectionTestUtils.setField(row, "viewerId", viewerId);
        ReflectionTestUtils.setField(row, "createdAt", NOW);
        values.forEach((field, value) -> ReflectionTestUtils.setField(row, field, value));
        return row;
    }

    public static ChatMessageRow messageRow(long messageId, long roomId, Long senderId, String nickname,
                                            ChatMessageType type, String content) {
        ChatMessageRow row = BeanUtils.instantiateClass(ChatMessageRow.class);
        ReflectionTestUtils.setField(row, "messageId", messageId);
        ReflectionTestUtils.setField(row, "roomId", roomId);
        ReflectionTestUtils.setField(row, "senderId", senderId);
        ReflectionTestUtils.setField(row, "senderNickname", nickname);
        ReflectionTestUtils.setField(row, "messageType", type);
        ReflectionTestUtils.setField(row, "content", content);
        ReflectionTestUtils.setField(row, "createdAt", NOW);
        return row;
    }

    public static <T> T request(String json, Class<T> type) {
        return JSON.readValue(json, type);
    }
}
