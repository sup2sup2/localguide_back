package com.masil.chat.service;

import static com.masil.chat.ChatFixtures.directRoom;
import static com.masil.chat.ChatFixtures.roomRow;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.masil.chat.dao.ChatMessageDao;
import com.masil.chat.dao.ChatParticipantDao;
import com.masil.chat.dao.ChatRoomDao;
import com.masil.chat.dto.ChatAccessEvent;
import com.masil.chat.dto.ChatBroadcastEvent;
import com.masil.file.service.FileService;

class ChatWithdrawalServiceTest {
    private static final long LEAVING = 5L;
    private static final long PARTNER = 7L;
    private static final long LEFT_EARLIER = 3L;
    private static final long REJOINED = 9L;

    private ChatRoomDao rooms;
    private ChatParticipantDao participants;
    private ChatMessageDao messages;
    private FileService files;
    private RecordingEvents events;
    private ChatWithdrawalService service;

    @BeforeEach
    void setUp() {
        rooms = mock(ChatRoomDao.class);
        participants = mock(ChatParticipantDao.class);
        messages = mock(ChatMessageDao.class);
        files = mock(FileService.class);
        events = new RecordingEvents();
        // Mockito는 Long 반환에 0을 돌려주므로, 참여자가 없을 때의 MyBatis 결과(null)를 맞춥니다.
        when(participants.findUserIdForShare(anyLong(), anyLong())).thenReturn(null);
        service = new ChatWithdrawalService(rooms, messages, files,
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
