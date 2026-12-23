package com.masil.chat.service;

import java.util.List;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.masil.chat.dao.ChatMessageDao;
import com.masil.chat.dao.ChatParticipantDao;
import com.masil.chat.dao.ChatRoomDao;
import com.masil.chat.domain.ChatRoom;
import com.masil.chat.domain.ChatRoomKeys;
import com.masil.chat.domain.ChatRoomType;
import com.masil.chat.dto.ChatAccessEvent;
import com.masil.chat.dto.ChatDirectRoomRequest;
import com.masil.chat.dto.ChatMessagePageResponse;
import com.masil.chat.dto.ChatMessageResponse;
import com.masil.chat.dto.ChatMessageRow;
import com.masil.chat.dto.ChatReadRequest;
import com.masil.chat.dto.ChatRoomResponse;
import com.masil.chat.dto.ChatRoomWrite;
import com.masil.file.service.FileService;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.user.dao.UserDao;
import com.masil.user.domain.User;

import lombok.RequiredArgsConstructor;

/**
 * 채팅방 REST API(F701)입니다. 방이 없거나 참여자가 아니면 방이 있는지 알리지 않도록 모두 404 NOT_FOUND입니다.
 */
@Service
@RequiredArgsConstructor
public class ChatRoomService {
    static final int DEFAULT_PAGE_SIZE = 30;
    static final int MAX_PAGE_SIZE = 100;

    private final ChatRoomDao rooms;
    private final ChatParticipantDao participants;
    private final ChatMessageDao messages;
    private final UserDao users;
    private final FileService files;
    private final ChatRoomSupport support;
    private final ApplicationEventPublisher events;

    /** 내 채팅방 목록입니다. 마지막 메시지(없으면 방 생성) 시각이 최근인 방부터입니다. */
    @Transactional(readOnly = true)
    public List<ChatRoomResponse> getMyRooms(long userId) {
        return rooms.findSummaries(userId, null, null).stream().map(ChatRoomResponse::from).toList();
    }

    /**
     * 나와 모집 글 작성자(가이드) targetUserId의 1:1 방(recruitId별로 하나)을 만들거나 기존 방을 돌려줍니다. 둘 중 방을 나갔던
     * 회원은 다시 참여자가 됩니다. targetUserId·recruitId가 없거나 자기 자신이면 400 INVALID_REQUEST, 없는 모집 글은
     * 404 NOT_FOUND, targetUserId가 그 글의 작성자가 아니면 403 FORBIDDEN입니다. 없는 회원도 작성자가 아니므로 403이라
     * 회원 ID가 있는지 드러나지 않습니다. 상대가 탈퇴해 읽기 전용이 된 방은 404 NOT_FOUND입니다.
     * 숨김·취소된 모집 글도 있으면 열 수 있습니다. 모집 글이 지워지면 방은 남고 recruit_id만 NULL이 되며(FK SET NULL),
     * room_key에는 그 ID가 남습니다. 모집 글 ID는 다시 쓰이지 않으므로 같은 키의 방이 있으면 그 글로 만든 방이고 그대로
     * 돌려줍니다. 글이 지워진 뒤에는 그 recruitId로 열 수 없고(404), 남은 방은 채팅 목록에서 씁니다.
     * <p>
     * 모집 글 확인은 이 트랜잭션의 첫 잠금으로, 공유 잠금 읽기입니다(확인과 방 INSERT 사이에 글이 지워지지 않도록).
     * 잠금 순서는 모집 글 → 방 행 → 참여자이고, 모집 글을 배타 잠금한 채 채팅방을 잠그는 F601 쪽(승인·신청 취소·모집 취소·
     * 탈퇴의 취소 알림)과 같은 순서라 교착하지 않습니다. 탈퇴는 REPEATABLE READ에서 그 회원의 모집 글을 인덱스로 잠글 때
     * 지난·취소된 글까지 모두 잠급니다. 그래서 탈퇴에서도 모집 글이 1:1 방보다 먼저 잠기고, 마지막의 CASCADE 삭제는
     * 이미 쥔 잠금입니다.
     * 앞선 잠금 없이 기다리므로 글이 잠겨 있으면 그 커밋만 기다립니다.
     * <p>
     * 같은 두 회원·recruitId의 방은 room_key UNIQUE로 하나만 생깁니다. 동시에 만들면 늦은 쪽의 INSERT가
     * 먼저 만든 트랜잭션의 커밋을 기다린 뒤 중복 키로 실패하고, 그 방을 다시 찾습니다.
     * <p>
     * READ COMMITTED로 실행합니다. REPEATABLE READ에서는 첫 일반 SELECT(회원 확인)에서 스냅숏이 고정돼, 중복 키 뒤
     * 다른 트랜잭션이 커밋한 방·참여자가 이후 일반 SELECT(참여 여부·방 요약)에 보이지 않아 404가 났습니다.
     * READ COMMITTED에서는 문장마다 최신 커밋을 봅니다. 방 행을 배타 잠금한 뒤 참여자를 넣으므로 같은 방을 동시에 여는
     * 요청은 줄을 서고, 늦은 쪽은 앞선 쪽이 커밋한 참여자·방을 그대로 읽습니다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ChatRoomResponse openDirectRoom(long userId, ChatDirectRoomRequest request) {
        if (request == null || request.getTargetUserId() == null || request.getTargetUserId() == userId
                || request.getRecruitId() == null || request.getRecruitId() <= 0) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        long targetUserId = request.getTargetUserId();
        long guideId = rooms.findRecruitAuthorForShare(request.getRecruitId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (guideId != targetUserId) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (users.findById(targetUserId).isEmpty()) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        String key = ChatRoomKeys.direct(userId, targetUserId, request.getRecruitId());
        Long roomId = rooms.findIdByKey(key);
        if (roomId == null) {
            roomId = createRoom(ChatRoomWrite.builder().roomType(ChatRoomType.DIRECT)
                    .recruitId(request.getRecruitId()).roomKey(key)
                    .userLowId(Math.min(userId, targetUserId)).userHighId(Math.max(userId, targetUserId)).build(),
                    rooms);
        }
        // 상대의 탈퇴 처리가 먼저 커밋됐으면 읽기 전용이거나(방이 남음) 지워졌으므로(혼자 남았던 방) 상대 없음과 같습니다.
        ChatRoom room = rooms.findByIdForUpdate(roomId).filter(locked -> !locked.isReadOnly())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        // READ COMMITTED이고 방 행을 잠갔으므로 exists는 최신 상태입니다. 이미 참여 중이면 INSERT 시도(중복 키)를 하지 않습니다.
        if (!participants.exists(roomId, userId)) {
            support.addParticipant(room, userId);
        }
        if (!participants.exists(roomId, targetUserId) && support.addParticipant(room, targetUserId)) {
            support.publishRoomUpdate(roomId, targetUserId, null);
        }
        return support.summary(userId, roomId);
    }

    /**
     * 메시지 이력을 최신순으로 돌려줍니다. cursor는 이전 응답의 nextCursor(그 메시지 ID 미만부터)이고,
     * size는 기본 30, 1~100입니다. 범위를 벗어나면 400 INVALID_REQUEST입니다.
     */
    @Transactional(readOnly = true)
    public ChatMessagePageResponse getMessages(long userId, long roomId, Long cursor, Integer size) {
        int limit = size == null ? DEFAULT_PAGE_SIZE : size;
        if (limit < 1 || limit > MAX_PAGE_SIZE || (cursor != null && cursor <= 0)) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        support.requireParticipant(roomId, userId);
        List<ChatMessageRow> rows = messages.findPage(roomId, cursor, limit + 1);
        boolean hasNext = rows.size() > limit;
        List<ChatMessageResponse> page = rows.stream().limit(limit).map(ChatMessageResponse::from).toList();
        String nextCursor = hasNext ? page.get(page.size() - 1).getMessageId() : null;
        return new ChatMessagePageResponse(page, nextCursor, hasNext);
    }

    /**
     * 마지막으로 읽은 메시지 위치를 앞으로만 옮깁니다. 이 방의 메시지가 아니면 400 INVALID_REQUEST입니다.
     * 커밋되면 내 다른 화면(탭)의 채팅 목록에도 미읽음 수를 보냅니다.
     * READ COMMITTED로 실행해, 처리하는 사이 커밋된 새 메시지도 미읽음 수에 넣습니다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ChatRoomResponse markRead(long userId, long roomId, ChatReadRequest request) {
        if (request == null || request.getLastReadMessageId() == null || request.getLastReadMessageId() <= 0) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        support.requireParticipant(roomId, userId);
        long messageId = request.getLastReadMessageId();
        if (!messages.existsInRoom(roomId, messageId)) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        participants.updateLastRead(roomId, userId, messageId);
        support.publishRoomUpdate(roomId, userId, null);
        return support.summary(userId, roomId);
    }

    /**
     * 방을 나갑니다(docs/features/chat-files.md, users.md "회원 탈퇴 정책" 4번).
     * <ul>
     *   <li>상대가 탈퇴해 읽기 전용이 된 DIRECT 방에서 남은 회원이 없게 되면 방과 메시지를 지우고,
     *       다른 메시지가 참조하지 않는 첨부 파일을 삭제 대기로 표시합니다(커밋 후 디스크·행 정리).</li>
     *   <li>일반 DIRECT 방은 모두 나가도 남습니다. 다시 열면 같은 방에 다시 참여합니다.</li>
     *   <li>GROUP 방은 모두 나가도 남습니다(가이드 모집이 다시 참여자를 넣을 수 있음).</li>
     *   <li>읽기 전용이 아닌 방(DIRECT·GROUP)에는 "{닉네임}님이 나갔습니다." LEAVE 메시지를 남깁니다. 방 구독자에게만
     *       실시간으로 보내고, 미읽음 수와 채팅 목록의 마지막 메시지에는 넣지 않습니다. 상대도 이미 나간 DIRECT 방에도
     *       남기며, 이때 받는 사람은 없습니다.</li>
     * </ul>
     * 방 행을 먼저 배타 잠금하므로 같은 방의 다시 참여·메시지 저장과 겹치지 않고, 남은 회원 확인은 잠금 읽기입니다.
     */
    @Transactional
    public void leave(long userId, long roomId) {
        ChatRoom room = rooms.findByIdForUpdate(roomId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (room.getRoomType() == ChatRoomType.GROUP) {
            // 가이드 모집의 신청 취소(ChatRoomCommandService.leaveGroupRoom)와 같은 처리입니다.
            if (!support.leaveGroup(room, userId, users.findById(userId).map(User::getNickname).orElse(null))) {
                throw new BusinessException(ErrorCode.NOT_FOUND);
            }
            return;
        }
        if (participants.delete(roomId, userId) == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        events.publishEvent(new ChatAccessEvent(ChatAccessEvent.Type.REVOKE, userId, roomId));
        if (!room.isReadOnly()) {
            support.saveLeaveMessage(roomId, users.findById(userId).map(User::getNickname).orElse(null));
            return;
        }
        if (!support.hasOtherDirectParticipant(room, userId)) {
            List<Long> attachments = support.lockAttachmentsOf(List.of(roomId));
            support.deleteRooms(List.of(roomId));
            files.markForDeletion(support.unreferenced(attachments));
        }
    }

    /**
     * room_key가 있는 방을 넣고 ID를 돌려줍니다. 같은 키를 다른 트랜잭션이 먼저 넣었으면 그 방 ID를 돌려줍니다.
     * 중복 키 오류 뒤에는 잠금 읽기로 찾아야 REPEATABLE READ의 스냅숏보다 늦게 커밋된 행도 보입니다. 이때 공유 잠금으로
     * 읽습니다. 실패한 INSERT가 room_key 항목에 이미 공유 잠금을 걸었으므로, 배타 잠금으로 올리면 같은 키에서 진 트랜잭션
     * 둘이 서로의 공유 잠금을 기다려 교착합니다. 돌려준 방의 다른 내용(참여자 등)은 호출한 쪽이 방 행(기본 키)을
     * {@code findByIdForUpdate}로 배타 잠금한 뒤 다룹니다.
     */
    static long createRoom(ChatRoomWrite write, ChatRoomDao rooms) {
        try {
            rooms.insert(write);
            return write.getRoomId();
        } catch (DuplicateKeyException ex) {
            Long existing = rooms.findIdByKeyForShare(write.getRoomKey());
            if (existing == null) {
                throw ex;
            }
            return existing;
        }
    }
}
