package com.masil.chat.service;

import static com.masil.chat.ChatFixtures.directRoom;
import static com.masil.chat.ChatFixtures.messageRow;
import static com.masil.chat.ChatFixtures.request;
import static com.masil.chat.ChatFixtures.room;
import static com.masil.chat.ChatFixtures.roomRow;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.LongStream;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.masil.chat.dao.ChatMessageDao;
import com.masil.chat.dao.ChatParticipantDao;
import com.masil.chat.dao.ChatRoomDao;
import com.masil.chat.domain.ChatMessageType;
import com.masil.chat.domain.ChatRoomType;
import com.masil.chat.dto.ChatAccessEvent;
import com.masil.chat.dto.ChatBroadcastEvent;
import com.masil.chat.dto.ChatDirectRoomRequest;
import com.masil.chat.dto.ChatMessagePageResponse;
import com.masil.chat.dto.ChatMessageWrite;
import com.masil.chat.dto.ChatReadRequest;
import com.masil.chat.dto.ChatRoomResponse;
import com.masil.chat.dto.ChatRoomWrite;
import com.masil.file.service.FileService;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.user.dao.UserDao;
import com.masil.user.domain.User;

class ChatRoomServiceTest {
    private static final long ME = 1L;
    private static final long TARGET = 2L;
    private static final long ROOM = 50L;
    private static final long RECRUIT = 7L;

    private ChatRoomDao rooms;
    private ChatParticipantDao participants;
    private ChatMessageDao messages;
    private UserDao users;
    private FileService files;
    private RecordingEvents events;
    private ChatRoomService service;

    @BeforeEach
    void setUp() {
        rooms = mock(ChatRoomDao.class);
        participants = mock(ChatParticipantDao.class);
        messages = mock(ChatMessageDao.class);
        users = mock(UserDao.class);
        files = mock(FileService.class);
        events = new RecordingEvents();
        // Mockito는 Long 반환에 0을 돌려주므로, 방이 없을 때의 MyBatis 결과(null)를 맞춥니다.
        when(rooms.findIdByKey(org.mockito.ArgumentMatchers.anyString())).thenReturn(null);
        when(participants.findUserIdForShare(anyLong(), anyLong())).thenReturn(null);
        ChatRoomSupport support = new ChatRoomSupport(rooms, participants, messages, events);
        service = new ChatRoomService(rooms, participants, messages, users, files, support, events);
        when(users.findById(TARGET)).thenReturn(Optional.of(user(TARGET, "가이드")));
        when(users.findById(ME)).thenReturn(Optional.of(user(ME, "여행자")));
        when(rooms.findRecruitAuthorForShare(RECRUIT)).thenReturn(Optional.of(TARGET));
        when(rooms.findSummaries(any(), any(), any())).thenAnswer(invocation -> {
            Long viewer = invocation.getArgument(0);
            Long roomId = invocation.getArgument(1);
            long room = roomId == null ? ROOM : roomId;
            return viewer == null ? List.of(roomRow(room, ME, Map.of()), roomRow(room, TARGET, Map.of()))
                    : List.of(roomRow(room, viewer, Map.of()));
        });
    }

    // ---- 1:1 방 생성·조회 ----

    @Test
    void openDirectRoomCreatesRoomWithDeterministicKeyAndAddsBothMembers() {
        doAnswer(invocation -> {
            ReflectionTestUtils.setField((Object) invocation.getArgument(0), "roomId", ROOM);
            return null;
        }).when(rooms).insert(any());
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.of(directRoom(ROOM, TARGET, TARGET + 10, false, null)));

        ChatRoomResponse room = service.openDirectRoom(TARGET + 10, direct(TARGET, 7L));

        ArgumentCaptor<ChatRoomWrite> write = ArgumentCaptor.forClass(ChatRoomWrite.class);
        verify(rooms).insert(write.capture());
        assertThat(write.getValue().getRoomType()).isEqualTo(ChatRoomType.DIRECT);
        assertThat(write.getValue().getRoomKey()).isEqualTo("direct:2:12:7");
        assertThat(write.getValue().getRecruitId()).isEqualTo(7L);
        // 탈퇴 시 인덱스로 찾도록 두 회원 ID를 작은 쪽·큰 쪽으로 따로 저장합니다.
        assertThat(write.getValue().getUserLowId()).isEqualTo(TARGET);
        assertThat(write.getValue().getUserHighId()).isEqualTo(TARGET + 10);
        // 모집 글을 먼저 공유 잠금으로 확인하고(F601과 같은 모집 글 → 방 순서), 참여자는 방 행을 잠근 뒤 넣습니다.
        InOrder order = inOrder(rooms, participants);
        order.verify(rooms).findRecruitAuthorForShare(RECRUIT);
        order.verify(rooms).insert(any());
        order.verify(rooms).findByIdForUpdate(ROOM);
        order.verify(participants).insert(ROOM, TARGET + 10, null);
        order.verify(participants).insert(ROOM, TARGET, null);
        assertThat(room.getRoomId()).isEqualTo(Long.toString(ROOM));
        assertThat(events.of(ChatAccessEvent.class)).hasSize(2);
        // 상대에게는 커밋 후 채팅 목록 갱신을 보냅니다.
        assertThat(events.of(ChatBroadcastEvent.class)).singleElement()
                .satisfies(event -> assertThat(event.getRoomUpdates()).containsOnlyKeys(TARGET));
    }

    @Test
    void openDirectRoomReturnsExistingRoomWithoutAddingMembersAgain() {
        when(rooms.findIdByKey("direct:1:2:7")).thenReturn(ROOM);
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.of(directRoom(ROOM, ME, TARGET, false, 9L)));
        when(participants.exists(ROOM, ME)).thenReturn(true);
        when(participants.exists(ROOM, TARGET)).thenReturn(true);

        assertThat(service.openDirectRoom(ME, direct(TARGET, RECRUIT)).getRoomId()).isEqualTo(Long.toString(ROOM));

        verify(rooms, never()).insert(any());
        verify(participants, never()).insert(anyLong(), anyLong(), any());
        assertThat(events.events).isEmpty();
    }

    @Test
    void rejoiningDoesNotCountEarlierMessagesAsUnread() {
        when(rooms.findIdByKey("direct:1:2:7")).thenReturn(ROOM);
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.of(directRoom(ROOM, ME, TARGET, false, 99L)));
        when(participants.exists(ROOM, TARGET)).thenReturn(true);

        service.openDirectRoom(ME, direct(TARGET, RECRUIT));

        // 읽음 위치는 잠근 방 행의 마지막 메시지 ID입니다(chat_messages를 잠그지 않음).
        verify(participants).insert(ROOM, ME, 99L);
        verify(participants, never()).insert(ROOM, TARGET, 99L);
        assertThat(events.of(ChatAccessEvent.class)).singleElement()
                .satisfies(event -> assertThat(event.getUserId()).isEqualTo(ME));
        assertThat(events.of(ChatBroadcastEvent.class)).isEmpty();
    }

    @Test
    void concurrentCreationFallsBackToTheWinnersRoomAndReadsItAfterLocking() {
        doThrow(new DuplicateKeyException("dup")).when(rooms).insert(any());
        when(rooms.findIdByKeyForShare("direct:1:2:7")).thenReturn(ROOM);
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.of(directRoom(ROOM, ME, TARGET, false, 40L)));
        when(participants.exists(ROOM, ME)).thenReturn(true);
        // 동시에 상대를 넣은 트랜잭션이 이겨도 오류 없이 넘어갑니다.
        doThrow(new DuplicateKeyException("dup")).when(participants).insert(ROOM, TARGET, 40L);

        ChatRoomResponse room = service.openDirectRoom(ME, direct(TARGET, RECRUIT));

        assertThat(room.getRoomId()).isEqualTo(Long.toString(ROOM));
        assertThat(events.events).isEmpty();
    }

    @Test
    void openDirectRoomRunsInReadCommittedSoItSeesTheWinnersCommit() throws Exception {
        Transactional tx = ChatRoomService.class.getMethod("openDirectRoom", long.class, ChatDirectRoomRequest.class)
                .getAnnotation(Transactional.class);
        assertThat(tx.isolation()).isEqualTo(Isolation.READ_COMMITTED);
    }

    @Test
    void openingRoomWhosePartnerJustWithdrewIsNotFound() {
        when(rooms.findIdByKey("direct:1:2:7")).thenReturn(ROOM);
        // 상대의 탈퇴 처리가 먼저 커밋되면 방은 읽기 전용이거나(남음) 없습니다(혼자 남았던 방).
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.of(directRoom(ROOM, ME, TARGET, true, null)));
        assertError(() -> service.openDirectRoom(ME, direct(TARGET, RECRUIT)), ErrorCode.NOT_FOUND);
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.empty());
        assertError(() -> service.openDirectRoom(ME, direct(TARGET, RECRUIT)), ErrorCode.NOT_FOUND);

        verify(participants, never()).insert(anyLong(), anyLong(), any());
        assertThat(events.events).isEmpty();
    }

    @Test
    void openDirectRoomWithMissingRecruitIsNotFoundBeforeTouchingRooms() {
        // 모집 글이 없으면(지워진 글 포함) 기존 방이 있어도 열지 않습니다.
        when(rooms.findRecruitAuthorForShare(RECRUIT)).thenReturn(Optional.empty());
        when(rooms.findIdByKey("direct:1:2:7")).thenReturn(ROOM);

        assertError(() -> service.openDirectRoom(ME, direct(TARGET, RECRUIT)), ErrorCode.NOT_FOUND);

        verify(rooms, never()).findIdByKey(any());
        verify(rooms, never()).insert(any());
        verify(rooms, never()).findByIdForUpdate(anyLong());
        verify(users, never()).findById(anyLong());
        assertThat(events.events).isEmpty();
    }

    /** 있는 회원이든 없는 회원이든 가이드가 아니면 같은 오류라, 회원 ID가 있는지 드러나지 않습니다. */
    @Test
    void openDirectRoomWithSomeoneOtherThanTheGuideIsForbiddenBeforeLookingUpTheMember() {
        when(users.findById(3L)).thenReturn(Optional.of(user(3L, "다른회원")));

        assertError(() -> service.openDirectRoom(ME, direct(3L, RECRUIT)), ErrorCode.FORBIDDEN);
        assertError(() -> service.openDirectRoom(ME, direct(99L, RECRUIT)), ErrorCode.FORBIDDEN);
        // 가이드가 문의한 회원에게 거꾸로 열 수도 없습니다.
        assertError(() -> service.openDirectRoom(TARGET, direct(ME, RECRUIT)), ErrorCode.FORBIDDEN);

        verify(users, never()).findById(anyLong());
        verify(rooms, never()).findIdByKey(any());
        verify(rooms, never()).insert(any());
        assertThat(events.events).isEmpty();
    }

    @Test
    void openDirectRoomValidation() {
        assertError(() -> service.openDirectRoom(ME, direct(ME, RECRUIT)), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.openDirectRoom(ME, direct(TARGET, null)), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.openDirectRoom(ME, request("{}", ChatDirectRoomRequest.class)),
                ErrorCode.INVALID_REQUEST);
        assertError(() -> service.openDirectRoom(ME, null), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.openDirectRoom(ME, direct(TARGET, 0L)), ErrorCode.INVALID_REQUEST);
        verify(rooms, never()).insert(any());
        verify(rooms, never()).findRecruitAuthorForShare(anyLong());
    }

    // ---- 메시지 이력 ----

    @Test
    void messagesArePagedNewestFirstWithCursor() {
        when(participants.exists(ROOM, ME)).thenReturn(true);
        when(messages.findPage(ROOM, 100L, 3)).thenReturn(LongStream.of(99, 98, 97)
                .mapToObj(id -> messageRow(id, ROOM, TARGET, "가이드", ChatMessageType.TEXT, "m" + id)).toList());

        ChatMessagePageResponse page = service.getMessages(ME, ROOM, 100L, 2);

        assertThat(page.getMessages()).extracting("messageId").containsExactly("99", "98");
        assertThat(page.isHasNext()).isTrue();
        assertThat(page.getNextCursor()).isEqualTo("98");

        when(messages.findPage(ROOM, null, 31)).thenReturn(List.of(
                messageRow(1L, ROOM, null, null, ChatMessageType.TEXT, "옛 메시지")));
        ChatMessagePageResponse last = service.getMessages(ME, ROOM, null, null);
        assertThat(last.isHasNext()).isFalse();
        assertThat(last.getNextCursor()).isNull();
        assertThat(last.getMessages().get(0).getSenderNickname()).isEqualTo("탈퇴한 회원");
    }

    @Test
    void messagesRequireParticipantAndValidPaging() {
        assertError(() -> service.getMessages(ME, ROOM, null, null), ErrorCode.NOT_FOUND);
        assertError(() -> service.getMessages(ME, ROOM, null, 0), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.getMessages(ME, ROOM, null, 101), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.getMessages(ME, ROOM, 0L, 10), ErrorCode.INVALID_REQUEST);
        verify(messages, never()).findPage(anyLong(), any(), any(Integer.class));
    }

    // ---- 읽음 ----

    @Test
    void markReadMovesCursorAndNotifiesOnlyMe() {
        when(participants.exists(ROOM, ME)).thenReturn(true);
        when(messages.existsInRoom(ROOM, 30L)).thenReturn(true);

        service.markRead(ME, ROOM, request("{\"lastReadMessageId\":\"30\"}", ChatReadRequest.class));

        verify(participants).updateLastRead(ROOM, ME, 30L);
        assertThat(events.of(ChatBroadcastEvent.class)).singleElement().satisfies(event -> {
            assertThat(event.getMessage()).isNull();
            assertThat(event.getRoomUpdates()).containsOnlyKeys(ME);
        });
    }

    @Test
    void markReadRejectsOtherRoomsMessageAndNonParticipant() {
        when(participants.exists(ROOM, ME)).thenReturn(true);
        assertError(() -> service.markRead(ME, ROOM, request("{\"lastReadMessageId\":31}", ChatReadRequest.class)),
                ErrorCode.INVALID_REQUEST);
        assertError(() -> service.markRead(ME, ROOM, request("{}", ChatReadRequest.class)),
                ErrorCode.INVALID_REQUEST);
        assertError(() -> service.markRead(TARGET, ROOM, request("{\"lastReadMessageId\":31}",
                ChatReadRequest.class)), ErrorCode.NOT_FOUND);
        verify(participants, never()).updateLastRead(anyLong(), anyLong(), anyLong());
    }

    // ---- 나가기 ----

    @Test
    void leavingReadOnlyDirectRoomAsLastMemberDeletesRoomAndOnlyUnreferencedAttachments() {
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.of(directRoom(ROOM, ME, TARGET, true, 30L)));
        when(participants.delete(ROOM, ME)).thenReturn(1);
        when(messages.findFileIdsInRooms(List.of(ROOM))).thenReturn(List.of(70L, 71L, 72L));
        when(messages.lockFiles(List.of(70L, 71L, 72L))).thenReturn(List.of(70L, 71L, 72L));
        // 72는 다른 방 메시지도 참조합니다(잠금 읽기로 확인).
        when(messages.findReferencedFileIdsForShare(List.of(70L, 71L, 72L))).thenReturn(List.of(72L, 72L));

        service.leave(ME, ROOM);

        // 방 → 파일 잠금 → 첨부 잠금 재조회 → 방 삭제 → 참조 확인(잠금 읽기) → 삭제 대기 표시 순서입니다.
        InOrder order = inOrder(rooms, participants, messages, files);
        order.verify(rooms).findByIdForUpdate(ROOM);
        order.verify(participants).findUserIdForShare(ROOM, TARGET);
        order.verify(messages).lockFiles(List.of(70L, 71L, 72L));
        order.verify(messages).findFileIdsInRoomsForShare(List.of(ROOM));
        order.verify(rooms).deleteById(ROOM);
        order.verify(messages).findReferencedFileIdsForShare(List.of(70L, 71L, 72L));
        order.verify(files).markForDeletion(List.of(70L, 71L));
        verify(messages, never()).insert(any());
        assertThat(events.of(ChatAccessEvent.class)).singleElement()
                .satisfies(event -> assertThat(event.getType()).isEqualTo(ChatAccessEvent.Type.REVOKE));
    }

    @Test
    void leavingReadOnlyDirectRoomWithoutAttachmentsDeletesOnlyTheRoom() {
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.of(directRoom(ROOM, ME, TARGET, true, null)));
        when(participants.delete(ROOM, ME)).thenReturn(1);

        service.leave(ME, ROOM);

        verify(rooms).deleteById(ROOM);
        verify(messages).findFileIdsInRoomsForShare(List.of(ROOM));
        verify(messages, never()).lockFiles(any());
        verify(messages, never()).findReferencedFileIdsForShare(any());
        verify(files).markForDeletion(List.of());
    }

    @Test
    void leavingFindsAttachmentsMissingFromAnOldSnapshotWithTheLockingRead() {
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.of(directRoom(ROOM, ME, TARGET, true, 30L)));
        when(participants.delete(ROOM, ME)).thenReturn(1);
        // 스냅숏 읽기에는 첨부가 없었지만 잠금 읽기에서 그 뒤 커밋된 첨부 70이 보입니다.
        when(messages.findFileIdsInRoomsForShare(List.of(ROOM))).thenReturn(List.of(70L));
        when(messages.lockFiles(List.of(70L))).thenReturn(List.of(70L));

        service.leave(ME, ROOM);

        InOrder order = inOrder(rooms, messages, files);
        order.verify(messages).findFileIdsInRoomsForShare(List.of(ROOM));
        order.verify(messages).lockFiles(List.of(70L));
        order.verify(rooms).deleteById(ROOM);
        order.verify(messages).findReferencedFileIdsForShare(List.of(70L));
        order.verify(files).markForDeletion(List.of(70L));
    }

    @Test
    void plainDirectRoomStaysWhenEveryoneLeaves() {
        // 상대가 이미 나갔어도 읽기 전용이 아니면 방은 남고, 다시 열면 같은 방에 다시 참여합니다.
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.of(directRoom(ROOM, ME, TARGET, false, null)));
        when(participants.delete(ROOM, ME)).thenReturn(1);
        stubSavedLeaveMessage(300L);

        service.leave(ME, ROOM);

        verify(rooms, never()).deleteById(anyLong());
        verify(messages).insert(any());
        verify(files, never()).markForDeletion(any());
    }

    @Test
    void readOnlyDirectRoomStaysWhileAnotherMemberRemains() {
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.of(directRoom(ROOM, ME, TARGET, true, null)));
        when(participants.delete(ROOM, ME)).thenReturn(1);
        when(participants.findUserIdForShare(ROOM, TARGET)).thenReturn(TARGET);

        service.leave(ME, ROOM);

        verify(rooms, never()).deleteById(anyLong());
        verify(files, never()).markForDeletion(any());
        // 읽기 전용 방에는 나가기 안내를 남기지 않습니다.
        verify(messages, never()).insert(any());
    }

    @Test
    void leavingGroupRoomLeavesLeaveMessageAndKeepsRoomEvenIfEmpty() {
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.of(room(ROOM, ChatRoomType.GROUP, false)));
        when(participants.delete(ROOM, ME)).thenReturn(1);
        stubSavedLeaveMessage(300L);

        service.leave(ME, ROOM);

        assertLeaveMessageSaved(300L);
        // GROUP 방은 남은 참여자가 없어도 지우지 않습니다(가이드 모집이 다시 참여자를 넣을 수 있음).
        verify(rooms, never()).deleteById(anyLong());
        verify(participants, never()).findUserIdForShare(anyLong(), anyLong());
    }

    @Test
    void leavingDirectRoomWithPartnerKeepsRoomAndLeavesLeaveMessage() {
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.of(room(ROOM, ChatRoomType.DIRECT, false)));
        when(participants.delete(ROOM, ME)).thenReturn(1);
        when(participants.findUserIdForShare(ROOM, TARGET)).thenReturn(TARGET);
        stubSavedLeaveMessage(300L);

        service.leave(ME, ROOM);

        assertLeaveMessageSaved(300L);
        verify(rooms, never()).deleteById(anyLong());
        verify(files, never()).markForDeletion(any());
    }

    private void stubSavedLeaveMessage(long messageId) {
        doAnswer(invocation -> {
            ReflectionTestUtils.setField((Object) invocation.getArgument(0), "messageId", messageId);
            return null;
        }).when(messages).insert(any());
        when(messages.findById(messageId)).thenReturn(Optional.of(
                messageRow(messageId, ROOM, null, null, ChatMessageType.LEAVE, "여행자님이 나갔습니다.")));
    }

    private void assertLeaveMessageSaved(long messageId) {
        ArgumentCaptor<ChatMessageWrite> write = ArgumentCaptor.forClass(ChatMessageWrite.class);
        verify(messages).insert(write.capture());
        assertThat(write.getValue().getMessageType()).isEqualTo(ChatMessageType.LEAVE);
        assertThat(write.getValue().getSenderId()).isNull();
        assertThat(write.getValue().getContent()).isEqualTo("여행자님이 나갔습니다.");
        verify(rooms).updateLastMessageId(ROOM, messageId);
        // 나간 회원의 구독을 먼저 끊고, 안내를 방 구독자에게만 보냅니다(채팅 목록 방 요약은 보내지 않음).
        assertThat(events.events).hasSize(2);
        assertThat(events.events.get(0)).isInstanceOf(ChatAccessEvent.class);
        ChatBroadcastEvent broadcast = (ChatBroadcastEvent) events.events.get(1);
        assertThat(broadcast.getMessage().getMessageType()).isEqualTo("SYSTEM");
        assertThat(broadcast.getMessage().getContent()).isEqualTo("여행자님이 나갔습니다.");
        assertThat(broadcast.getRoomUpdates()).isEmpty();
    }

    @Test
    void leavingUnknownRoomOrRoomIAmNotInIsNotFound() {
        assertError(() -> service.leave(ME, ROOM), ErrorCode.NOT_FOUND);
        when(rooms.findByIdForUpdate(ROOM)).thenReturn(Optional.of(room(ROOM, ChatRoomType.GROUP, false)));
        assertError(() -> service.leave(ME, ROOM), ErrorCode.NOT_FOUND);
        verify(participants, never()).findUserIdForShare(anyLong(), anyLong());
        verify(files, never()).markForDeletion(isNull());
        assertThat(events.events).isEmpty();
    }

    private static ChatDirectRoomRequest direct(long target, Long recruitId) {
        return request("{\"targetUserId\":\"" + target + "\""
                + (recruitId == null ? "" : ",\"recruitId\":" + recruitId) + "}", ChatDirectRoomRequest.class);
    }

    static User user(long id, String nickname) {
        return new User(id, "GOOGLE", "p" + id, nickname, "USER", null, null, null, null);
    }

    static void assertError(ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(code));
    }
}
