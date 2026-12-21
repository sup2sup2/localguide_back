package com.masil.chat.service;

import static com.masil.chat.ChatFixtures.groupRoom;
import static com.masil.chat.ChatFixtures.messageRow;
import static com.masil.chat.ChatFixtures.room;
import static com.masil.chat.ChatFixtures.roomRow;
import static com.masil.chat.service.ChatRoomServiceTest.assertError;
import static com.masil.chat.service.ChatRoomServiceTest.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.chat.dao.ChatMessageDao;
import com.masil.chat.dao.ChatParticipantDao;
import com.masil.chat.dao.ChatRoomDao;
import com.masil.chat.domain.ChatMessageType;
import com.masil.chat.domain.ChatRoomType;
import com.masil.chat.dto.ChatAccessEvent;
import com.masil.chat.dto.ChatBroadcastEvent;
import com.masil.chat.dto.ChatMessageWrite;
import com.masil.chat.dto.ChatRoomWrite;
import com.masil.global.exception.ErrorCode;
import com.masil.user.dao.UserDao;

class ChatRoomCommandServiceTest {
    private static final long OWNER = 1L;
    private static final long MEMBER = 2L;
    private static final long ROOM = 50L;

    private ChatRoomDao rooms;
    private ChatParticipantDao participants;
    private ChatMessageDao messages;
    private RecordingEvents events;
    private ChatRoomCommandService service;

    @BeforeEach
    void setUp() {
        rooms = mock(ChatRoomDao.class);
        participants = mock(ChatParticipantDao.class);
        messages = mock(ChatMessageDao.class);
        UserDao users = mock(UserDao.class);
        events = new RecordingEvents();
        // Mockito는 Long 반환에 0을 돌려주므로, 방이 없을 때의 MyBatis 결과(null)를 맞춥니다.
        when(rooms.findIdByKey(org.mockito.ArgumentMatchers.anyString())).thenReturn(null);
        service = new ChatRoomCommandService(rooms, users,
                new ChatRoomSupport(rooms, participants, messages, events));
        when(users.findById(OWNER)).thenReturn(Optional.of(user(OWNER, "가이드")));
        when(users.findById(MEMBER)).thenReturn(Optional.of(user(MEMBER, "참여자")));
        when(rooms.findSummaries(any(), any(), any())).thenAnswer(invocation -> {
            Long viewer = invocation.getArgument(0);
            return List.of(roomRow(ROOM, viewer == null ? OWNER : viewer,
                    Map.of("roomType", ChatRoomType.GROUP)));
        });
    }

    @Test
    void createGroupRoomOncePerRecruitAndAddOwner() {
        doAnswer(invocation -> {
            ReflectionTestUtils.setField((Object) invocation.getArgument(0), "roomId", ROOM);
            return null;
        }).when(rooms).insert(any());
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.of(groupRoom(ROOM, null)));

        assertThat(service.createGroupRoom(7L, "북촌 산책 모임", OWNER)).isEqualTo(ROOM);

        ArgumentCaptor<ChatRoomWrite> write = ArgumentCaptor.forClass(ChatRoomWrite.class);
        verify(rooms).insert(write.capture());
        assertThat(write.getValue().getRoomType()).isEqualTo(ChatRoomType.GROUP);
        assertThat(write.getValue().getRoomKey()).isEqualTo("group:7");
        assertThat(write.getValue().getTitle()).isEqualTo("북촌 산책 모임");
        assertThat(write.getValue().getUserLowId()).isNull();
        assertThat(write.getValue().getUserHighId()).isNull();
        verify(participants).insert(ROOM, OWNER, null);
        assertThat(events.of(ChatAccessEvent.class)).hasSize(1);

        // 이미 있으면 기존 방이고, 방장 참여는 중복 키로 확인합니다(스냅숏 읽기로 판단하지 않음).
        when(rooms.findIdByKey("group:7")).thenReturn(ROOM);
        doThrow(new DuplicateKeyException("dup")).when(participants).insert(ROOM, OWNER, null);
        assertThat(service.createGroupRoom(7L, "북촌 산책 모임", OWNER)).isEqualTo(ROOM);
        verify(rooms).insert(any());
        assertThat(events.of(ChatAccessEvent.class)).hasSize(1);
        verify(participants, never()).exists(anyLong(), anyLong());
    }

    @Test
    void concurrentGroupRoomCreationUsesTheWinnersRoomWithSharedLockingRead() {
        doThrow(new DuplicateKeyException("dup")).when(rooms).insert(any());
        when(rooms.findIdByKeyForShare("group:7")).thenReturn(ROOM);
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.of(groupRoom(ROOM, 12L)));

        assertThat(service.createGroupRoom(7L, "북촌 산책 모임", OWNER)).isEqualTo(ROOM);

        // 중복 키 뒤에는 공유 잠금 읽기로 찾고(진 트랜잭션끼리 교착하지 않도록), 방 행을 배타 잠금한 뒤 방장을 넣습니다.
        verify(rooms).findIdByKeyForShare("group:7");
        verify(participants).insert(ROOM, OWNER, 12L);
    }

    @Test
    void createGroupRoomValidation() {
        assertError(() -> service.createGroupRoom(0L, "모임", OWNER), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.createGroupRoom(7L, " ", OWNER), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.createGroupRoom(7L, "가".repeat(101), OWNER), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.createGroupRoom(7L, "모임", 99L), ErrorCode.NOT_FOUND);
        verify(rooms, never()).insert(any());
    }

    @Test
    void addParticipantIsIdempotentAndOnlyForGroupRooms() {
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.of(groupRoom(ROOM, 40L)));

        assertThat(service.addParticipant(ROOM, MEMBER)).isTrue();
        // 방 행을 배타 잠금한 채 읽은 마지막 메시지 ID가 읽음 위치입니다(들어오기 전 메시지는 미읽음 아님).
        verify(rooms).findByIdForUpdate(ROOM);
        verify(participants).insert(ROOM, MEMBER, 40L);
        assertThat(events.of(ChatAccessEvent.class)).singleElement()
                .satisfies(event -> assertThat(event.getType()).isEqualTo(ChatAccessEvent.Type.GRANT));
        assertThat(events.of(ChatBroadcastEvent.class)).singleElement()
                .satisfies(event -> assertThat(event.getRoomUpdates()).containsOnlyKeys(MEMBER));

        doThrow(new DuplicateKeyException("dup")).when(participants).insert(ROOM, MEMBER, 40L);
        assertThat(service.addParticipant(ROOM, MEMBER)).isFalse();
        assertThat(events.events).hasSize(2);
        verify(participants, never()).exists(anyLong(), anyLong());

        when(rooms.findByIdForUpdate(51L)).thenReturn(Optional.of(room(51L, ChatRoomType.DIRECT, false)));
        assertError(() -> service.addParticipant(51L, MEMBER), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.addParticipant(52L, MEMBER), ErrorCode.NOT_FOUND);
        assertError(() -> service.addParticipant(ROOM, 99L), ErrorCode.NOT_FOUND);
    }

    @Test
    void systemMessageHasNoSenderAndIsBroadcast() {
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.of(room(ROOM, ChatRoomType.DIRECT, true)));
        doAnswer(invocation -> {
            ReflectionTestUtils.setField((Object) invocation.getArgument(0), "messageId", 300L);
            return null;
        }).when(messages).insert(any());
        when(messages.findById(300L)).thenReturn(Optional.of(
                messageRow(300L, ROOM, null, null, ChatMessageType.SYSTEM, "모집이 취소되었습니다")));

        // 읽기 전용 방에도 시스템 메시지는 남깁니다.
        assertThat(service.sendSystemMessage(ROOM, "모집이 취소되었습니다")).isEqualTo(300L);

        ArgumentCaptor<ChatMessageWrite> write = ArgumentCaptor.forClass(ChatMessageWrite.class);
        verify(messages).insert(write.capture());
        assertThat(write.getValue().getSenderId()).isNull();
        assertThat(write.getValue().getMessageType()).isEqualTo(ChatMessageType.SYSTEM);
        // 방 행을 배타 잠금한 채 저장하고 방의 마지막 메시지 ID를 갱신합니다.
        verify(rooms).findByIdForUpdate(ROOM);
        verify(rooms).updateLastMessageId(ROOM, 300L);
        assertThat(events.of(ChatBroadcastEvent.class)).singleElement()
                .satisfies(event -> assertThat(event.getMessage().getSenderNickname()).isNull());

        assertError(() -> service.sendSystemMessage(ROOM, " "), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.sendSystemMessage(51L, "안내"), ErrorCode.NOT_FOUND);
        verify(messages).insert(any());
        verify(participants, never()).insert(anyLong(), anyLong(), any());
    }
}
