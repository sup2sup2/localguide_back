package com.masil.chat.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.masil.chat.dao.ChatMessageDao;
import com.masil.chat.dao.ChatRoomDao;
import com.masil.chat.domain.ChatRoom;
import com.masil.chat.domain.ChatRoomType;
import com.masil.chat.dto.ChatAccessEvent;
import com.masil.file.service.FileService;
import com.masil.user.dao.UserDao;
import com.masil.user.domain.User;

import lombok.RequiredArgsConstructor;

/**
 * 회원 탈퇴의 채팅 처리입니다(docs/features/users.md "회원 탈퇴 정책" 4·5번). 참여 중인 GROUP 방에는
 * "{닉네임}님이 탈퇴했습니다." 시스템 메시지를 남깁니다(그 회원이 작성한 모집 글의 방은 제외).
 * 탈퇴 트랜잭션 안에서, users 행을 잠그기({@code findByIdForUpdate} 등)·지우기 전에 {@link #handleWithdrawal(long)}을 부릅니다.
 * 이 회원과의 1:1 방을 다시 열거나 새로 만드는 쪽은 방 행을 잠근 채 참여자를 넣고, 이 회원이 보내는 메시지는 방 행을 잠근 채
 * 저장됩니다. 둘 다 FK 확인으로 이 회원의 users 행을 공유 잠금합니다. users 행을 먼저 배타 잠금한 채 이 메서드에서 그 방
 * 잠금(새 방이면 방 인덱스 항목)을 기다리면 두 트랜잭션이 서로를 기다려 교착합니다.
 * 이 순서(이 메서드 → users 행 잠금)에서도 이 회원 본인이 동시에 CHAT 파일을 올리면 드물게 교착합니다.
 * 업로드 INSERT가 FK 확인으로 users 행을 공유 잠금한 뒤 이 메서드의 업로드 잠금(idx_files_uploader 간격 잠금)을
 * 기다리고, 이 트랜잭션은 그 users 행을 배타 잠금하려고 기다립니다.
 * 이 회원이 동시에 보내는 메시지도, INSERT가 FK 확인으로 users 행을 공유 잠금한 뒤 이 메서드의 메시지 잠금 읽기
 * (참조 확인)가 건 간격 잠금을 기다리면 같은 식으로 교착합니다.
 * 또 스냅숏보다 늦게 지울 방에 붙은 다른 회원의 파일을 같은 순간 이웃한 방에 보내면 드물게 교착합니다
 * ({@link ChatRoomSupport#lockAttachmentsOf} 참고). 어느 경우든 InnoDB가 감지해 한쪽을 롤백합니다.
 * 모집 취소 시스템 메시지처럼 채팅방을 잠그는 다른 채팅 작업은 이 메서드보다 먼저 부르는 것이 좋습니다
 * (이 메서드가 잡은 파일·메시지 잠금을 쥔 채 다른 방 잠금을 기다리지 않도록).
 * 예외로, users 행을 지울 때 그 회원 모집 글의 CASCADE 삭제가 그 글에 연결된 방의 recruit_id를 SET NULL로 바꾸며 방 행을
 * 잠급니다(V13). 취소 알림을 보내지 않은 지난·취소된 글의 방은 이때 처음 잠기므로, 그 방에서 이 트랜잭션의 잠금을 기다리는
 * 메시지 전송과 드물게 교착할 수 있고 InnoDB가 한쪽을 롤백합니다.
 */
@Service
@RequiredArgsConstructor
public class ChatWithdrawalService {
    private final ChatRoomDao rooms;
    private final ChatMessageDao messages;
    private final UserDao users;
    private final FileService files;
    private final ChatRoomSupport support;
    private final ApplicationEventPublisher events;

    /**
     * 탈퇴하는 회원의 채팅 데이터를 정리합니다. 호출한 트랜잭션이 없으면 IllegalTransactionStateException입니다.
     * <ol>
     *   <li>이 회원이 두 회원 중 한 명인 1:1 방(이미 나간 방 포함)을 인덱스로 찾아 잠그고 읽기 전용으로 바꿉니다.</li>
     *   <li>이 회원이 참여 중인 GROUP 방 중 이 회원이 작성한 모집 글의 방이 아닌 방을 일반 읽기로 찾아 방 ID 순으로 잠그고,
     *       참여자에서 빼며 "{닉네임}님이 탈퇴했습니다." 시스템 메시지를 남깁니다(미읽음 수·방 요약에 반영).
     *       작성한 모집 글의 방은 건너뜁니다. 모임 전 글의 방에는 모집 취소 알림이 남고, 참여자 행은 users 행을 지울 때
     *       CASCADE로 지워집니다. 방 ID를 찾는 읽기는 스냅숏 읽기라 스냅숏보다 늦게 들어간 방은 빠질 수 있고, 그 방의
     *       참여자 행도 CASCADE로 지워집니다. 닉네임은 users 행을 지우기 전에 읽습니다.</li>
     *   <li>그중 상대가 참여 중이지 않은 방(이 회원이 혼자 남았거나 둘 다 나간 방)은 남은 회원이 없는 읽기 전용 1:1 방이 되므로
     *       방·메시지를 지웁니다. 상대 참여 여부는 잠금 읽기라 스냅숏보다 늦게 다시 참여한 상대도 봅니다.
     *       GROUP 방은 이 회원 혼자였어도 지우지 않습니다.</li>
     *   <li>지운 방의 첨부와 이 회원이 올린 CHAT 파일 중 남은 메시지가 참조하지 않는 파일을 삭제 대기로 표시합니다.
     *       파일 행을 잠근 뒤 잠금 읽기로 참조를 확인하므로, 동시에 다른 방에 붙은 파일은 지우지 않습니다.</li>
     * </ol>
     * 잠금 순서는 방(1:1 방 → GROUP 방) → 참여자(고유 키 잠금 읽기·삭제) → 메시지 INSERT(GROUP 방 안내) → 파일
     * → 메시지 잠금 읽기입니다. GROUP 방 안내는 파일·메시지 잠금 읽기보다 먼저 저장합니다. 방 → 파일 → 메시지 순서는 메시지 저장과 같습니다.
     * 파일은 이 회원의 업로드를 지울 방의 첨부보다 먼저 잠급니다. 첨부를 다시 확인하는 메시지 잠금 읽기
     * ({@link ChatRoomSupport#lockAttachmentsOf})의 간격 잠금을 쥔 채, 이 회원이 동시에 다른 방에 보내는 자기 파일을
     * 기다리지 않게 하기 위해서입니다.
     * 이후 users 행을 지우면 FK로 메시지의 sender_id는 NULL("탈퇴한 회원"), 참여자 행은 삭제됩니다.
     * 커밋되면 GROUP 방 안내를 방 구독자와 남은 참여자에게, 읽기 전용이 된 방의 상대에게 방 요약을 보내고
     * 이 회원의 WebSocket 연결을 끊습니다.
     * <p>
     * 1:1 방을 GROUP 방보다 먼저 잠그므로, 여러 방을 방 ID 순으로 잠그는 모집 취소 알림과 1:1 방 ID가 GROUP 방 ID보다 큰
     * 경우에 드물게 교착할 수 있습니다. InnoDB가 감지해 한쪽을 롤백합니다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void handleWithdrawal(long userId) {
        String nickname = users.findById(userId).map(User::getNickname).orElse(null);
        List<Long> groupRoomIds = rooms.findGroupRoomIdsForWithdrawalNotice(userId);
        List<ChatRoom> directRooms = new ArrayList<>(rooms.findDirectRoomsOfLowUserForUpdate(userId));
        directRooms.addAll(rooms.findDirectRoomsOfHighUserForUpdate(userId));
        directRooms.sort(Comparator.comparing(ChatRoom::getRoomId));
        List<ChatRoom> groupRooms = groupRoomIds.stream().sorted()
                .map(roomId -> rooms.findByIdForUpdate(roomId).orElse(null))
                .filter(room -> room != null && room.getRoomType() == ChatRoomType.GROUP).toList();
        List<Long> directRoomIds = directRooms.stream().map(ChatRoom::getRoomId).toList();
        if (!directRoomIds.isEmpty()) {
            rooms.markReadOnly(directRoomIds);
        }
        List<Long> deletedRooms = directRooms.stream()
                .filter(room -> !support.hasOtherDirectParticipant(room, userId))
                .map(ChatRoom::getRoomId).toList();
        groupRooms.forEach(room -> support.withdrawFromGroup(room, userId, nickname));

        Set<Long> lockedFiles = new LinkedHashSet<>(messages.lockChatUploads(userId));
        lockedFiles.addAll(support.lockAttachmentsOf(deletedRooms));
        support.deleteRooms(deletedRooms);
        files.markForDeletion(support.unreferenced(lockedFiles));

        for (Long roomId : directRoomIds) {
            if (!deletedRooms.contains(roomId)) {
                support.publishRoomUpdate(roomId, null, userId);
            }
        }
        events.publishEvent(new ChatAccessEvent(ChatAccessEvent.Type.CLOSE_USER, userId, null));
    }
}
