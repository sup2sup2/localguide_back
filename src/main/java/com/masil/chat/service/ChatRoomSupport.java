package com.masil.chat.service;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

import com.masil.chat.dao.ChatMessageDao;
import com.masil.chat.dao.ChatParticipantDao;
import com.masil.chat.dao.ChatRoomDao;
import com.masil.chat.domain.ChatDisplay;
import com.masil.chat.domain.ChatMessageType;
import com.masil.chat.domain.ChatRoom;
import com.masil.chat.dto.ChatAccessEvent;
import com.masil.chat.dto.ChatBroadcastEvent;
import com.masil.chat.dto.ChatMessageResponse;
import com.masil.chat.dto.ChatMessageWrite;
import com.masil.chat.dto.ChatRoomResponse;
import com.masil.chat.dto.ChatRoomRow;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import lombok.RequiredArgsConstructor;

/**
 * 채팅 서비스들이 같이 쓰는 작업입니다. 호출한 서비스의 트랜잭션 안에서만 부릅니다.
 * 실시간 전송은 이벤트로 남겨 두고, 커밋된 뒤에만 {@link ChatBroadcaster}가 보냅니다.
 * <p>
 * 잠금 순서: 방 행(chat_rooms, FOR UPDATE) → 참여자 행(고유 키 잠금 읽기·삭제) → 파일 행(files, FOR UPDATE)
 * → 메시지(chat_messages) 잠금 읽기·INSERT·삭제. 예외는 {@link #lockAttachmentsOf}의 3단계입니다(드문 교착, javadoc 참고).
 * 모집 글 행(guide_recruits)은 방 행보다 먼저 잠급니다. F601이 모집 글을 배타 잠금한 채 채팅방을 다루고,
 * {@code ChatRoomService.openDirectRoom}도 방보다 먼저 모집 글을 공유 잠금합니다.
 * 메시지 저장·참여자 추가·나가기·탈퇴는 모두 방 행을 먼저 배타 잠금해 방 단위로 줄을 세웁니다. 탈퇴가 잠그는 방은 그 회원의
 * 1:1 방과, 탈퇴 안내를 남길 GROUP 방(그 회원이 작성한 모집 글의 방은 제외)입니다. 제외한 GROUP 방의 참여자 행은
 * users 행을 지울 때 FK CASCADE로 지워지고, 메시지의 sender_id는 SET NULL이 되며, 둘 다 방 잠금 없이 처리됩니다.
 * <p>
 * 참여자 행을 고유 키(방·회원) 일치로 잠금 읽기·삭제할 때 행이 없으면 그 자리의 간격에도 잠금이 걸려, 이웃한 방에 참여자를
 * 넣는 INSERT를 막을 수 있습니다. 그래도 파일 행보다 먼저 해도 되는 것은 참여자를 넣는 경로
 * ({@code ChatRoomService.openDirectRoom}, {@code ChatRoomCommandService.createGroupRoom·addParticipant})가 방 행만
 * 잠근 채 넣고 파일 행 잠금을 쥐지 않기 때문입니다.
 * chat_messages를 room_id 범위로 잠금 읽기하면 인덱스에서 이웃한 다른 방의 INSERT까지 간격 잠금으로 막으므로,
 * 파일 행을 잠그기 전에는 하지 않습니다(다른 방에 같은 파일을 보내는 트랜잭션과 교착).
 */
@Component
@RequiredArgsConstructor
class ChatRoomSupport {
    private final ChatRoomDao rooms;
    private final ChatParticipantDao participants;
    private final ChatMessageDao messages;
    private final ApplicationEventPublisher events;

    /** 방이 없거나 참여자가 아니면 방이 있는지 알리지 않도록 404 NOT_FOUND입니다. */
    void requireParticipant(long roomId, long userId) {
        if (!participants.exists(roomId, userId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
    }

    /**
     * 참여자로 넣습니다. 이미 있으면 false입니다. lockedRoom은 이 트랜잭션에서 {@code findByIdForUpdate}로 잠근 방이어야 합니다.
     * <p>
     * 스냅숏 읽기로 참여 여부를 먼저 보지 않고 바로 넣습니다. 고유 키 검사는 최신 커밋을 보므로, 스냅숏이 오래돼도
     * 이미 있으면 중복 키(false)이고 없으면 들어갑니다. 읽음 위치는 잠근 방 행의 마지막 메시지 ID입니다. 메시지를 저장하는
     * 트랜잭션도 방 행을 배타 잠금하므로 그 값이 지금까지 커밋된 이 방의 마지막 메시지입니다.
     */
    boolean addParticipant(ChatRoom lockedRoom, long userId) {
        long roomId = lockedRoom.getRoomId();
        try {
            participants.insert(roomId, userId, lockedRoom.getLastMessageId());
        } catch (DuplicateKeyException ex) {
            return false;
        }
        events.publishEvent(new ChatAccessEvent(ChatAccessEvent.Type.GRANT, userId, roomId));
        return true;
    }

    /**
     * 그룹방에서 회원을 뺍니다. 참여 중이 아니면 아무것도 하지 않고 false입니다. 빼면 그 회원의 구독을 끊고(커밋 후)
     * "{닉네임}님이 나갔습니다." LEAVE 메시지를 남깁니다({@link #saveLeaveMessage}). 방은 남은 참여자가 없어도 지우지 않습니다.
     * lockedRoom은 이 트랜잭션에서 {@code findByIdForUpdate}로 잠근 GROUP 방이어야 합니다. 참여자 삭제는 최신 커밋을 봅니다.
     */
    boolean leaveGroup(ChatRoom lockedRoom, long userId, String nickname) {
        long roomId = lockedRoom.getRoomId();
        if (participants.delete(roomId, userId) == 0) {
            return false;
        }
        events.publishEvent(new ChatAccessEvent(ChatAccessEvent.Type.REVOKE, userId, roomId));
        saveLeaveMessage(roomId, nickname);
        return true;
    }

    /**
     * 탈퇴하는 회원을 그룹방에서 빼고 "{닉네임}님이 탈퇴했습니다." 시스템 메시지를 남깁니다. 참여 중이 아니면 아무것도 하지 않고
     * false입니다. 시스템 메시지라 남은 참여자의 미읽음 수에 들어가고 방 요약도 보냅니다. 구독은 탈퇴 처리가 연결을 끊으므로
     * 따로 끊지 않습니다. lockedRoom은 이 트랜잭션에서 {@code findByIdForUpdate}로 잠근 GROUP 방이어야 합니다.
     */
    boolean withdrawFromGroup(ChatRoom lockedRoom, long userId, String nickname) {
        long roomId = lockedRoom.getRoomId();
        if (participants.delete(roomId, userId) == 0) {
            return false;
        }
        saveMessage(ChatMessageWrite.builder().roomId(roomId).messageType(ChatMessageType.SYSTEM)
                .content(ChatDisplay.withdrewMessage(nickname)).build());
        return true;
    }

    /**
     * "{닉네임}님이 나갔습니다." LEAVE 메시지를 저장하고, 커밋되면 방 구독자에게만 보냅니다. LEAVE는 미읽음 수와 채팅 목록의
     * 마지막 메시지에 넣지 않으므로 참여자 목록 화면({@code /sub/users/{userId}/chat-updates})에는 방 요약을 보내지 않습니다.
     * 호출한 쪽이 이 트랜잭션에서 방 행을 {@code findByIdForUpdate}로 잠근 뒤 부릅니다.
     */
    void saveLeaveMessage(long roomId, String nickname) {
        save(ChatMessageWrite.builder().roomId(roomId).messageType(ChatMessageType.LEAVE)
                .content(ChatDisplay.leftMessage(nickname)).build(), false);
    }

    /**
     * DIRECT 방에서 userId가 아닌 쪽 회원이 아직 참여 중인지 잠금 읽기로 확인합니다(스냅숏보다 늦은 다시 참여도 봄).
     * lockedRoom은 이 트랜잭션에서 배타 잠금한 방이어야 합니다. 참여자 추가·삭제도 방 행을 잠그므로 결과가 커밋까지 유지됩니다.
     */
    boolean hasOtherDirectParticipant(ChatRoom lockedRoom, long userId) {
        Long other = lockedRoom.otherDirectUserId(userId);
        return other != null && participants.findUserIdForShare(lockedRoom.getRoomId(), other) != null;
    }

    /**
     * 메시지를 저장하고, 커밋되면 방 구독자와 참여자 목록 화면에 보냅니다.
     * 호출한 쪽이 이 트랜잭션에서 방 행을 {@code findByIdForUpdate}로 잠근 뒤 부릅니다(방의 마지막 메시지 ID도 갱신).
     */
    long saveMessage(ChatMessageWrite write) {
        return save(write, true);
    }

    private long save(ChatMessageWrite write, boolean withRoomUpdates) {
        messages.insert(write);
        long messageId = write.getMessageId();
        rooms.updateLastMessageId(write.getRoomId(), messageId);
        ChatMessageResponse message = messages.findById(messageId).map(ChatMessageResponse::from)
                .orElseThrow(() -> new IllegalStateException("Saved message is missing: " + messageId));
        events.publishEvent(new ChatBroadcastEvent(write.getRoomId(), message,
                withRoomUpdates ? roomUpdates(write.getRoomId(), null, null) : Map.of()));
        return messageId;
    }

    /**
     * 커밋되면 방 요약을 {@code /sub/users/{userId}/chat-updates}로 보냅니다.
     * onlyUserId가 null이면 방의 모든 참여자에게 보내고, withdrawnUserId는 받는 사람에서 빼고 탈퇴한 것처럼 보여 줍니다.
     */
    void publishRoomUpdate(long roomId, Long onlyUserId, Long withdrawnUserId) {
        Map<Long, ChatRoomResponse> updates = roomUpdates(roomId, onlyUserId, withdrawnUserId);
        if (!updates.isEmpty()) {
            events.publishEvent(new ChatBroadcastEvent(roomId, null, updates));
        }
    }

    /** userId 기준의 방 요약입니다. 참여자가 아니면 404 NOT_FOUND입니다. */
    ChatRoomResponse summary(long userId, long roomId) {
        return rooms.findSummaries(userId, roomId, null).stream().findFirst().map(ChatRoomResponse::from)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    /**
     * 지울 방(이 트랜잭션에서 배타 잠금함)의 메시지가 참조하는 첨부 파일 행을 잠그고 그 ID를 돌려줍니다.
     * 방이 잠겨 있어 그 방에는 새 메시지가 들어오지 않습니다.
     * <ol>
     *   <li>스냅숏 읽기로 구한 후보 파일을 잠급니다(방 → 파일, 메시지 전송과 같은 순서).</li>
     *   <li>파일을 잠근 뒤 지울 방의 첨부를 잠금 읽기로 다시 읽습니다. 같은 트랜잭션에서 앞서 일반 SELECT를 해 스냅숏이
     *       방 잠금보다 먼저 만들어졌으면, 그사이 커밋된 첨부가 1의 후보에서 빠지기 때문입니다.</li>
     *   <li>1에서 잠그지 못한 파일이 있으면 그것도 잠가 합칩니다.</li>
     * </ol>
     * 3은 메시지 잠금 읽기 뒤에 파일을 잠그므로 드물게 교착할 수 있습니다. 스냅숏이 오래됐고 그사이 새 첨부가 있으며,
     * 같은 파일을 이웃한 방(2의 간격 잠금에 걸리는 방)에 동시에 보내는 경우입니다. InnoDB가 감지해 한쪽을 롤백합니다.
     * 메시지 잠금 읽기를 파일 잠금보다 먼저 하면 이런 전송 모두와 교착하므로 이 순서를 씁니다.
     */
    List<Long> lockAttachmentsOf(Collection<Long> lockedRoomIds) {
        if (lockedRoomIds.isEmpty()) {
            return List.of();
        }
        List<Long> candidates = messages.findFileIdsInRooms(lockedRoomIds);
        Set<Long> locked = new LinkedHashSet<>(candidates.isEmpty() ? List.of() : messages.lockFiles(candidates));
        Set<Long> candidateSet = new HashSet<>(candidates);
        List<Long> missed = messages.findFileIdsInRoomsForShare(lockedRoomIds).stream()
                .filter(id -> !candidateSet.contains(id)).distinct().sorted().toList();
        if (!missed.isEmpty()) {
            locked.addAll(messages.lockFiles(missed));
        }
        return List.copyOf(locked);
    }

    /** 방을 지웁니다(참여자·메시지는 CASCADE). 첨부는 먼저 {@link #lockAttachmentsOf}로 잠가 둡니다. */
    void deleteRooms(Collection<Long> lockedRoomIds) {
        lockedRoomIds.forEach(rooms::deleteById);
    }

    /**
     * 잠근 파일 중 남은 메시지가 하나도 참조하지 않는 파일 ID를 돌려줍니다. 호출한 쪽이
     * {@code FileService.markForDeletion}으로 정리합니다.
     * <p>
     * 참조 확인은 잠금 읽기라 스냅숏보다 늦게 커밋된 메시지(다른 방에 같은 파일을 보낸 경우 포함)와 이 트랜잭션에서
     * 지운 방의 메시지를 반영합니다. 파일을 메시지에 붙이려면 그 파일 행 잠금이 필요하므로, 파일 행을 잠근 동안에는
     * 새 참조가 생기지 않습니다.
     */
    List<Long> unreferenced(Collection<Long> lockedFileIds) {
        if (lockedFileIds.isEmpty()) {
            return List.of();
        }
        Set<Long> referenced = new HashSet<>(messages.findReferencedFileIdsForShare(lockedFileIds));
        return lockedFileIds.stream().filter(id -> !referenced.contains(id)).distinct().toList();
    }

    private Map<Long, ChatRoomResponse> roomUpdates(long roomId, Long onlyUserId, Long withdrawnUserId) {
        Map<Long, ChatRoomResponse> updates = new LinkedHashMap<>();
        for (ChatRoomRow row : rooms.findSummaries(onlyUserId, roomId, withdrawnUserId)) {
            if (!row.getViewerId().equals(withdrawnUserId)) {
                updates.put(row.getViewerId(), ChatRoomResponse.from(row));
            }
        }
        return updates;
    }
}
