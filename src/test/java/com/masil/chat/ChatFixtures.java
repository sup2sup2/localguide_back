package com.masil.chat;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import org.springframework.beans.BeanUtils;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.chat.domain.ChatMessageType;
import com.masil.chat.domain.ChatRoom;
import com.masil.chat.domain.ChatRoomKeys;
import com.masil.chat.domain.ChatRoomType;
import com.masil.chat.dto.ChatMessageRow;
import com.masil.chat.dto.ChatRoomRow;

import tools.jackson.databind.json.JsonMapper;

/** 채팅 테스트에서 쓰는 행·요청 객체와, 통합 테스트용 모집 글 도우미입니다. */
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

    /**
     * 통합 테스트용 가이드 모집 글(guide_recruits)을 넣고 ID를 돌려줍니다. 지역은 V4의 종로구(11110)입니다.
     * 작성자 회원을 지우면 함께 지워지지만(CASCADE), 테스트 정리에서는 {@link #deleteRecruits}로 먼저 지웁니다.
     */
    public static long insertRecruit(JdbcClient jdbc, long userId, String title) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO guide_recruits (user_id, region_code, title, description, meeting_at, meeting_place,
                                            max_participants)
                VALUES (:userId, '11110', :title, '채팅 테스트', :meetingAt, '광화문', 5)
                """).param("userId", userId).param("title", title)
                .param("meetingAt", LocalDateTime.now().plusDays(7).truncatedTo(ChronoUnit.SECONDS))
                .update(key, "recruit_id");
        return key.getKey().longValue();
    }

    /** 테스트가 만든 모집 글과 그 글에 연결된 채팅방을 지웁니다(참여자·메시지·신청은 CASCADE). */
    public static void deleteRecruits(JdbcClient jdbc, List<Long> recruitIds) {
        if (recruitIds.isEmpty()) {
            return;
        }
        jdbc.sql("DELETE FROM chat_rooms WHERE recruit_id IN (:ids)").param("ids", recruitIds).update();
        jdbc.sql("DELETE FROM guide_recruits WHERE recruit_id IN (:ids)").param("ids", recruitIds).update();
    }
}
