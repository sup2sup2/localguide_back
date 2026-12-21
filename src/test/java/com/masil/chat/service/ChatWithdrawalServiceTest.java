package com.masil.chat.service;

import static com.masil.chat.ChatFixtures.directRoom;
import static com.masil.chat.ChatFixtures.groupRoom;
import static com.masil.chat.ChatFixtures.messageRow;
import static com.masil.chat.ChatFixtures.roomRow;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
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
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.masil.chat.dao.ChatMessageDao;
import com.masil.chat.dao.ChatParticipantDao;
import com.masil.chat.dao.ChatRoomDao;
import com.masil.chat.dto.ChatAccessEvent;
import com.masil.chat.domain.ChatMessageType;
import com.masil.chat.dto.ChatBroadcastEvent;
import com.masil.chat.dto.ChatMessageWrite;
import com.masil.file.service.FileService;
import com.masil.user.dao.UserDao;

class ChatWithdrawalServiceTest {
    private static final long LEAVING = 5L;
    private static final long PARTNER = 7L;
    private static final long LEFT_EARLIER = 3L;
    private static final long REJOINED = 9L;

    private ChatRoomDao rooms;
    private ChatParticipantDao participants;
    private ChatMessageDao messages;
    private UserDao users;
    private FileService files;
    private RecordingEvents events;
    private ChatWithdrawalService service;

    @BeforeEach
    void setUp() {
        rooms = mock(ChatRoomDao.class);
        participants = mock(ChatParticipantDao.class);
        messages = mock(ChatMessageDao.class);
        users = mock(UserDao.class);
        files = mock(FileService.class);
        events = new RecordingEvents();
        when(users.findById(LEAVING)).thenReturn(Optional.of(ChatRoomServiceTest.user(LEAVING, "떠나는회원")));
        // Mockito는 Long 반환에 0을 돌려주므로, 참여자가 없을 때의 MyBatis 결과(null)를 맞춥니다.
        when(participants.findUserIdForShare(anyLong(), anyLong())).thenReturn(null);
        service = new ChatWithdrawalService(rooms, messages, users, files,
                new ChatRoomSupport(rooms, participants, messages, events), events);
    }

    @Test
    void directRoomsBecomeReadOnlyRoomsWithoutPartnerAreDeletedAndUnreferencedFilesAreMarked() {
        // 10: 상대 참여 중, 11: 상대가 이미 나감(이 회원 혼자), 12: 상대가 나갔다가 다시 참여함
        when(rooms.findDirectRoomsOfLowUserForUpdate(LEAVING)).thenReturn(List.of(
                directRoom(12L, LEAVING, REJOINED, false, null), directRoom(10L, LEAVING, PARTNER, false, null)));
        when(rooms.findDirectRoomsOfHighUserForUpdate(LEAVING)).thenReturn(List.of(
                directRoom(11L, LEFT_EARLIER, LEAVING, false, null)));
        when(participants.findUserIdForShare(10L, PARTNER)).thenReturn(PARTNER);
        when(participants.findUserIdForShare(12L, REJOINED)).thenReturn(REJOINED);
        when(messages.findFileIdsInRooms(List.of(11L))).thenReturn(List.of(70L));
        when(messages.lockFiles(List.of(70L))).thenReturn(List.of(70L));
        when(messages.findFileIdsInRoomsForShare(List.of(11L))).thenReturn(List.of(70L, 70L));
        when(messages.lockChatUploads(LEAVING)).thenReturn(List.of(70L, 71L, 72L));
        // 72는 남는 방의 메시지가 참조합니다(잠금 읽기로 확인).
        when(messages.findReferencedFileIdsForShare(any())).thenReturn(List.of(72L));
        when(rooms.findSummaries(null, 10L, LEAVING)).thenReturn(List.of(
                roomRow(10L, LEAVING, Map.of()), roomRow(10L, PARTNER, Map.of("readOnly", true))));
        when(rooms.findSummaries(null, 12L, LEAVING)).thenReturn(List.of(
                roomRow(12L, REJOINED, Map.of("readOnly", true))));

        service.handleWithdrawal(LEAVING);

        // 잠금 순서: 방(인덱스) → 상대 참여 잠금 읽기 → 이 회원의 업로드 → 첨부 후보 파일 → 첨부 잠금 재조회
        // → 방 삭제 → 참조 잠금 읽기 → 삭제 대기 표시
        InOrder order = inOrder(rooms, participants, messages, files);
        order.verify(rooms).findDirectRoomsOfLowUserForUpdate(LEAVING);
        order.verify(rooms).findDirectRoomsOfHighUserForUpdate(LEAVING);
        order.verify(rooms).markReadOnly(List.of(10L, 11L, 12L));
        order.verify(participants).findUserIdForShare(10L, PARTNER);
        order.verify(participants).findUserIdForShare(11L, LEFT_EARLIER);
        order.verify(participants).findUserIdForShare(12L, REJOINED);
        order.verify(messages).lockChatUploads(LEAVING);
        order.verify(messages).lockFiles(List.of(70L));
        order.verify(messages).findFileIdsInRoomsForShare(List.of(11L));
        order.verify(rooms).deleteById(11L);
        order.verify(messages).findReferencedFileIdsForShare(java.util.Set.of(70L, 71L, 72L));
        order.verify(files).markForDeletion(List.of(70L, 71L));
        verify(rooms, never()).deleteById(10L);
        verify(rooms, never()).deleteById(12L);
        // 잠금 재조회에서 새 첨부가 없으면 파일을 더 잠그지 않습니다.
        verify(messages).lockFiles(any());

        // 커밋 후: 남은 상대에게만 읽기 전용 방 요약을 보내고, 탈퇴 회원의 연결을 끊습니다.
        assertThat(events.of(ChatBroadcastEvent.class)).hasSize(2).allSatisfy(event ->
                assertThat(event.getRoomUpdates()).doesNotContainKey(LEAVING));
        assertThat(events.of(ChatBroadcastEvent.class)).first().satisfies(event -> {
            assertThat(event.getRoomId()).isEqualTo(10L);
            assertThat(event.getRoomUpdates()).containsOnlyKeys(PARTNER);
            assertThat(event.getRoomUpdates().get(PARTNER).isReadOnly()).isTrue();
        });
        assertThat(events.of(ChatAccessEvent.class)).singleElement().satisfies(event -> {
            assertThat(event.getType()).isEqualTo(ChatAccessEvent.Type.CLOSE_USER);
            assertThat(event.getUserId()).isEqualTo(LEAVING);
        });
    }

    @Test
    void groupRoomsGetWithdrawalNoticeBeforeFileLocks() {
        // 30·20: 탈퇴 안내를 남길 GROUP 방(작성한 모집 글의 방은 매퍼가 이미 뺌), 21: 그사이 이미 나간 방
        when(rooms.findGroupRoomIdsForWithdrawalNotice(LEAVING)).thenReturn(List.of(30L, 20L, 21L));
        when(rooms.findDirectRoomsOfLowUserForUpdate(LEAVING)).thenReturn(List.of(
                directRoom(10L, LEAVING, PARTNER, false, null)));
        when(participants.findUserIdForShare(10L, PARTNER)).thenReturn(PARTNER);
        when(rooms.findByIdForUpdate(20L)).thenReturn(Optional.of(groupRoom(20L, null)));
        when(rooms.findByIdForUpdate(21L)).thenReturn(Optional.of(groupRoom(21L, null)));
        when(rooms.findByIdForUpdate(30L)).thenReturn(Optional.of(groupRoom(30L, null)));
        when(participants.delete(20L, LEAVING)).thenReturn(1);
        when(participants.delete(21L, LEAVING)).thenReturn(0);
        when(participants.delete(30L, LEAVING)).thenReturn(1);
        Map<Long, ChatMessageWrite> saved = new java.util.HashMap<>();
        doAnswer(invocation -> {
            ChatMessageWrite write = invocation.getArgument(0);
            long messageId = 400L + saved.size();
            ReflectionTestUtils.setField(write, "messageId", messageId);
            saved.put(messageId, write);
            return null;
        }).when(messages).insert(any());
        when(messages.findById(anyLong())).thenAnswer(invocation -> {
            long messageId = invocation.getArgument(0);
            ChatMessageWrite write = saved.get(messageId);
            return Optional.of(messageRow(messageId, write.getRoomId(), null, null, write.getMessageType(),
                    write.getContent()));
        });
        when(rooms.findSummaries(null, 20L, null)).thenReturn(List.of(roomRow(20L, PARTNER, Map.of())));
        when(rooms.findSummaries(null, 30L, null)).thenReturn(List.of(roomRow(30L, PARTNER, Map.of())));

        service.handleWithdrawal(LEAVING);

        // 닉네임은 users 행을 지우기 전에 읽고, 방 ID는 잠그지 않고 찾은 뒤 1:1 방 → GROUP 방(ID 순)으로 잠급니다.
        // 참여자를 빼고 안내를 저장하는 일은 파일·메시지 잠금보다 먼저 합니다.
        InOrder order = inOrder(users, rooms, participants, messages);
        order.verify(users).findById(LEAVING);
        order.verify(rooms).findGroupRoomIdsForWithdrawalNotice(LEAVING);
        order.verify(rooms).findDirectRoomsOfLowUserForUpdate(LEAVING);
        order.verify(rooms).findByIdForUpdate(20L);
        order.verify(rooms).findByIdForUpdate(21L);
        order.verify(rooms).findByIdForUpdate(30L);
        order.verify(participants).delete(20L, LEAVING);
        order.verify(messages).insert(any());
        order.verify(participants).delete(21L, LEAVING);
        order.verify(participants).delete(30L, LEAVING);
        order.verify(messages).insert(any());
        order.verify(messages).lockChatUploads(LEAVING);

        ArgumentCaptor<ChatMessageWrite> writes = ArgumentCaptor.forClass(ChatMessageWrite.class);
        verify(messages, org.mockito.Mockito.times(2)).insert(writes.capture());
        assertThat(writes.getAllValues()).extracting(ChatMessageWrite::getRoomId).containsExactly(20L, 30L);
        assertThat(writes.getAllValues()).allSatisfy(write -> {
            assertThat(write.getMessageType()).isEqualTo(ChatMessageType.SYSTEM);
            assertThat(write.getSenderId()).isNull();
            assertThat(write.getContent()).isEqualTo("떠나는회원님이 탈퇴했습니다.");
        });
        verify(rooms).updateLastMessageId(20L, 400L);
        verify(rooms).updateLastMessageId(30L, 401L);
        verify(rooms, never()).deleteById(anyLong());
        // 커밋 후: 안내를 방 구독자와 남은 참여자의 채팅 목록에 보냅니다.
        List<ChatBroadcastEvent> notices = events.of(ChatBroadcastEvent.class).stream()
                .filter(event -> event.getMessage() != null).toList();
        assertThat(notices).extracting(ChatBroadcastEvent::getRoomId).containsExactly(20L, 30L);
        assertThat(notices).allSatisfy(event -> {
            assertThat(event.getMessage().getMessageType()).isEqualTo("SYSTEM");
            assertThat(event.getRoomUpdates()).containsOnlyKeys(PARTNER);
        });
    }

    @Test
    void attachmentsCommittedAfterTheSnapshotAreFoundByTheLockingReadAndLockedToo() {
        // 스냅숏이 방 잠금보다 먼저 만들어져, 그 뒤 커밋된 첨부 73·74가 후보(스냅숏 읽기)에서 빠진 경우입니다.
        when(rooms.findDirectRoomsOfLowUserForUpdate(LEAVING)).thenReturn(List.of(
                directRoom(11L, LEAVING, LEFT_EARLIER, false, null)));
        when(messages.findFileIdsInRooms(List.of(11L))).thenReturn(List.of(70L));
        when(messages.lockFiles(List.of(70L))).thenReturn(List.of(70L));
        when(messages.findFileIdsInRoomsForShare(List.of(11L))).thenReturn(List.of(74L, 70L, 73L, 74L));
        when(messages.lockFiles(List.of(73L, 74L))).thenReturn(List.of(73L, 74L));

        service.handleWithdrawal(LEAVING);

        // 후보를 잠근 뒤 잠금 읽기로 다시 읽고, 빠졌던 파일만 파일 ID 순으로 더 잠근 다음 방을 지웁니다.
        InOrder order = inOrder(rooms, messages, files);
        order.verify(messages).lockChatUploads(LEAVING);
        order.verify(messages).lockFiles(List.of(70L));
        order.verify(messages).findFileIdsInRoomsForShare(List.of(11L));
        order.verify(messages).lockFiles(List.of(73L, 74L));
        order.verify(rooms).deleteById(11L);
        order.verify(messages).findReferencedFileIdsForShare(java.util.Set.of(70L, 73L, 74L));
        order.verify(files).markForDeletion(List.of(70L, 73L, 74L));
    }

    @Test
    void userWithoutChatsOnlyClosesConnections() {
        service.handleWithdrawal(LEAVING);

        verify(rooms, never()).markReadOnly(any());
        verify(rooms, never()).deleteById(anyLong());
        verify(messages, never()).lockFiles(any());
        verify(messages, never()).findReferencedFileIdsForShare(any());
        verify(files).markForDeletion(List.of());
        assertThat(events.of(ChatAccessEvent.class)).hasSize(1);
        assertThat(events.of(ChatBroadcastEvent.class)).isEmpty();
    }

    @Test
    void mustRunInsideTheWithdrawalTransaction() throws Exception {
        Transactional tx = ChatWithdrawalService.class.getMethod("handleWithdrawal", long.class)
                .getAnnotation(Transactional.class);
        assertThat(tx.propagation()).isEqualTo(Propagation.MANDATORY);
    }
}
