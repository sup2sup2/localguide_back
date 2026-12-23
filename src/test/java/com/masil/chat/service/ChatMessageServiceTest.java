package com.masil.chat.service;

import static com.masil.chat.ChatFixtures.messageRow;
import static com.masil.chat.ChatFixtures.request;
import static com.masil.chat.ChatFixtures.room;
import static com.masil.chat.ChatFixtures.roomRow;
import static com.masil.chat.service.ChatRoomServiceTest.assertError;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.chat.dao.ChatMessageDao;
import com.masil.chat.dao.ChatParticipantDao;
import com.masil.chat.dao.ChatRoomDao;
import com.masil.chat.domain.ChatMessageType;
import com.masil.chat.domain.ChatRoomType;
import com.masil.chat.dto.ChatBroadcastEvent;
import com.masil.chat.dto.ChatMessageSendRequest;
import com.masil.chat.dto.ChatMessageWrite;
import com.masil.file.domain.FileDomainType;
import com.masil.file.domain.StoredFile;
import com.masil.file.service.FileService;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

class ChatMessageServiceTest {
    private static final long ME = 1L;
    private static final long OTHER = 2L;
    private static final long ROOM = 50L;

    private ChatRoomDao rooms;
    private ChatParticipantDao participants;
    private ChatMessageDao messages;
    private FileService files;
    private RecordingEvents events;
    private ChatMessageService service;

    @BeforeEach
    void setUp() {
        rooms = mock(ChatRoomDao.class);
        participants = mock(ChatParticipantDao.class);
        messages = mock(ChatMessageDao.class);
        files = mock(FileService.class);
        events = new RecordingEvents();
        service = new ChatMessageService(rooms, files, new ChatRoomSupport(rooms, participants, messages, events));
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.of(room(ROOM, ChatRoomType.DIRECT, false)));
        when(participants.exists(ROOM, ME)).thenReturn(true);
        when(participants.findUserIdForShare(ROOM, OTHER)).thenReturn(OTHER);
        doAnswer(invocation -> {
            ReflectionTestUtils.setField((Object) invocation.getArgument(0), "messageId", 300L);
            return null;
        }).when(messages).insert(any());
        when(messages.findById(300L)).thenReturn(Optional.of(
                messageRow(300L, ROOM, ME, "여행자", ChatMessageType.TEXT, "안녕하세요")));
        when(rooms.findSummaries(null, ROOM, null)).thenReturn(List.of(
                roomRow(ROOM, ME, Map.of()), roomRow(ROOM, OTHER, Map.of("unreadCount", 1L))));
    }

    @Test
    void textMessageIsSavedAndBroadcastToRoomAndEveryParticipantAfterCommit() {
        long id = service.send(ME, send("{\"roomId\":\"50\",\"messageType\":\"TEXT\",\"content\":\"안녕하세요\"}"));

        assertThat(id).isEqualTo(300L);
        ArgumentCaptor<ChatMessageWrite> write = ArgumentCaptor.forClass(ChatMessageWrite.class);
        verify(messages).insert(write.capture());
        assertThat(write.getValue().getSenderId()).isEqualTo(ME);
        assertThat(write.getValue().getMessageType()).isEqualTo(ChatMessageType.TEXT);
        assertThat(write.getValue().getContent()).isEqualTo("안녕하세요");
        assertThat(write.getValue().getFileId()).isNull();
        // 방 행을 배타 잠금한 채 저장하고 방의 마지막 메시지 ID를 갱신합니다.
        verify(rooms).findByIdForUpdate(ROOM);
        verify(rooms).updateLastMessageId(ROOM, 300L);
        assertThat(events.of(ChatBroadcastEvent.class)).singleElement().satisfies(event -> {
            assertThat(event.getRoomId()).isEqualTo(ROOM);
            assertThat(event.getMessage().getMessageId()).isEqualTo("300");
            assertThat(event.getRoomUpdates()).containsOnlyKeys(ME, OTHER);
            assertThat(event.getRoomUpdates().get(OTHER).getUnreadCount()).isEqualTo(1);
        });
        verifyNoInteractions(files);
    }

    /** DB 열(VARCHAR(1000))과 화면처럼 이모지도 한 글자로 셉니다. */
    @Test
    void lengthIsCountedInCodePoints() {
        String emoji = "\uD83D\uDE00";

        assertThat(service.send(ME, send("{\"roomId\":50,\"messageType\":\"TEXT\",\"content\":\""
                + emoji.repeat(1000) + "\"}"))).isEqualTo(300L);
        assertError(() -> service.send(ME, send("{\"roomId\":50,\"messageType\":\"TEXT\",\"content\":\""
                + emoji.repeat(1001) + "\"}")), ErrorCode.INVALID_REQUEST);
    }

    @Test
    void invalidPayloadsAreRejectedBeforeTouchingTheRoom() {
        for (String body : List.of(
                "{\"messageType\":\"TEXT\",\"content\":\"a\"}",
                "{\"roomId\":50,\"content\":\"a\"}",
                "{\"roomId\":50,\"messageType\":\"SYSTEM\",\"content\":\"a\"}",
                "{\"roomId\":50,\"messageType\":\"text\",\"content\":\"a\"}",
                "{\"roomId\":50,\"messageType\":\"TEXT\",\"content\":\"   \"}",
                "{\"roomId\":50,\"messageType\":\"TEXT\",\"content\":\"\u200B\u3164\"}",
                "{\"roomId\":50,\"messageType\":\"TEXT\",\"content\":\"" + "가".repeat(1001) + "\"}",
                "{\"roomId\":50,\"messageType\":\"TEXT\",\"content\":\"a\",\"fileId\":3}",
                "{\"roomId\":50,\"messageType\":\"IMAGE\"}",
                "{\"roomId\":50,\"messageType\":\"FILE\",\"fileId\":3,\"content\":\"설명\"}")) {
            assertError(() -> service.send(ME, send(body)), ErrorCode.INVALID_REQUEST);
        }
        assertError(() -> service.send(ME, null), ErrorCode.INVALID_REQUEST);
        verifyNoInteractions(rooms, messages, files);
    }

    @Test
    void textAtMaxLengthIsAccepted() {
        service.send(ME, send("{\"roomId\":50,\"messageType\":\"TEXT\",\"content\":\"" + "가".repeat(1000) + "\"}"));
        verify(messages).insert(any());
    }

    @Test
    void nonParticipantAndMissingRoomLookNotFound() {
        assertError(() -> service.send(OTHER, text(ROOM)), ErrorCode.NOT_FOUND);
        assertError(() -> service.send(ME, text(51L)), ErrorCode.NOT_FOUND);
        verify(messages, never()).insert(any());
    }

    @Test
    void readOnlyRoomRejectsMessages() {
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.of(room(ROOM, ChatRoomType.DIRECT, true)));

        assertError(() -> service.send(ME, text(ROOM)), ErrorCode.CHAT_ROOM_READ_ONLY);
        verify(messages, never()).insert(any());
    }

    @Test
    void attachmentsMustBeMyUsableChatFilesAndImagesMustBeImages() {
        when(files.requireUsable(10L, ME, FileDomainType.CHAT)).thenReturn(file(10L, "image/png"));
        when(files.requireUsable(11L, ME, FileDomainType.CHAT)).thenReturn(file(11L, "application/pdf"));
        when(files.requireUsable(12L, ME, FileDomainType.CHAT))
                .thenThrow(new BusinessException(ErrorCode.FILE_NOT_FOUND));

        service.send(ME, send("{\"roomId\":50,\"messageType\":\"IMAGE\",\"fileId\":\"10\"}"));
        service.send(ME, send("{\"roomId\":50,\"messageType\":\"FILE\",\"fileId\":11,\"content\":\"\"}"));
        assertError(() -> service.send(ME, send("{\"roomId\":50,\"messageType\":\"IMAGE\",\"fileId\":11}")),
                ErrorCode.UNSUPPORTED_FILE_TYPE);
        assertError(() -> service.send(ME, send("{\"roomId\":50,\"messageType\":\"FILE\",\"fileId\":12}")),
                ErrorCode.FILE_NOT_FOUND);

        ArgumentCaptor<ChatMessageWrite> write = ArgumentCaptor.forClass(ChatMessageWrite.class);
        verify(messages, org.mockito.Mockito.times(2)).insert(write.capture());
        assertThat(write.getAllValues()).extracting(ChatMessageWrite::getFileId).containsExactly(10L, 11L);
        assertThat(write.getAllValues()).extracting(ChatMessageWrite::getMessageType)
                .containsExactly(ChatMessageType.IMAGE, ChatMessageType.FILE);
        assertThat(write.getAllValues()).extracting(ChatMessageWrite::getContent).containsOnlyNulls();
    }

    @Test
    void readOnlyCheckRunsBeforeFileLookup() {
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.of(room(ROOM, ChatRoomType.DIRECT, true)));

        assertError(() -> service.send(ME, send("{\"roomId\":50,\"messageType\":\"FILE\",\"fileId\":11}")),
                ErrorCode.CHAT_ROOM_READ_ONLY);
        verify(files, never()).requireUsable(anyLong(), anyLong(), any(FileDomainType.class));
    }

    @Test
    void directRoomRejectsMessagesWhileThePartnerIsAway() {
        when(participants.findUserIdForShare(ROOM, OTHER)).thenReturn(null);

        assertError(() -> service.send(ME, text(ROOM)), ErrorCode.CHAT_PARTNER_LEFT);
        // 첨부 확인보다 먼저 거부합니다.
        assertError(() -> service.send(ME, send("{\"roomId\":50,\"messageType\":\"FILE\",\"fileId\":11}")),
                ErrorCode.CHAT_PARTNER_LEFT);
        verify(messages, never()).insert(any());
        verifyNoInteractions(files);
        assertThat(events.events).isEmpty();

        // 상대가 다시 참여하면 보낼 수 있습니다.
        when(participants.findUserIdForShare(ROOM, OTHER)).thenReturn(OTHER);
        assertThat(service.send(ME, text(ROOM))).isEqualTo(300L);
    }

    @Test
    void readOnlyAndParticipantChecksRunBeforeThePartnerCheck() {
        when(participants.findUserIdForShare(ROOM, OTHER)).thenReturn(null);
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.of(room(ROOM, ChatRoomType.DIRECT, true)));

        assertError(() -> service.send(ME, text(ROOM)), ErrorCode.CHAT_ROOM_READ_ONLY);
        assertError(() -> service.send(OTHER, text(ROOM)), ErrorCode.NOT_FOUND);
    }

    @Test
    void groupRoomAcceptsMessagesEvenWhenAlone() {
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.of(room(ROOM, ChatRoomType.GROUP, false)));

        assertThat(service.send(ME, text(ROOM))).isEqualTo(300L);
        verify(participants, never()).findUserIdForShare(anyLong(), anyLong());
    }

    private static ChatMessageSendRequest text(long roomId) {
        return send("{\"roomId\":" + roomId + ",\"messageType\":\"TEXT\",\"content\":\"안녕\"}");
    }

    private static ChatMessageSendRequest send(String json) {
        return request(json, ChatMessageSendRequest.class);
    }

    private static StoredFile file(long id, String contentType) {
        return new StoredFile(id, ME, FileDomainType.CHAT, "a", "s", "chat/x", contentType, 1L, null, null);
    }
}
