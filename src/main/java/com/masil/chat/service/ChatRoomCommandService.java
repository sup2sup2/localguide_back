package com.masil.chat.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.masil.chat.dao.ChatRoomDao;
import com.masil.chat.domain.ChatMessageType;
import com.masil.chat.domain.ChatRoom;
import com.masil.chat.domain.ChatRoomKeys;
import com.masil.chat.domain.ChatRoomType;
import com.masil.chat.dto.ChatMessageWrite;
import com.masil.chat.dto.ChatRoomWrite;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.user.dao.UserDao;
import com.masil.user.domain.User;

import lombok.RequiredArgsConstructor;

/**
 * 다른 기능이 채팅방을 다룰 때 쓰는 공개 메서드입니다. 가이드 모집(F601)의 승인 시 그룹방 초대·시스템 메시지,
 * 참여 신청 취소 시 그룹방 나가기, 모집 취소·회원 탈퇴의 "모집이 취소되었습니다" 알림에서 부릅니다.
 * <p>
 * 모든 메서드는 호출한 트랜잭션에 참여하고(없으면 새로 시작), 실시간 전송은 그 트랜잭션이 커밋된 뒤에만 합니다.
 * 롤백되면 아무것도 보내지 않습니다.
 * <p>
 * 참여자 추가와 시스템 메시지 저장은 방 행을 배타 잠금(FOR UPDATE)해 방 단위로 줄을 세웁니다. 같은 방에 대한 승인
 * 트랜잭션 둘이 동시에 {@link #addParticipant}·{@link #sendSystemMessage}를 불러도 교착 없이 차례로 처리됩니다.
 * 호출한 트랜잭션은 이 메서드들 뒤에 다른 채팅방을 잠그는 작업을 길게 이어 가지 않는 것이 좋습니다(잠금은 커밋까지 유지).
 */
@Service
@RequiredArgsConstructor
public class ChatRoomCommandService {
    static final int MAX_TITLE_LENGTH = 100;

    private final ChatRoomDao rooms;
    private final UserDao users;
    private final ChatRoomSupport support;

    /**
     * 모집 글의 그룹방을 만들고 방장(ownerUserId)을 참여자로 넣습니다. 모집 글마다 그룹방은 하나이고,
     * 이미 있으면 기존 방 ID를 돌려줍니다(방장 참여는 다시 확인).
     * 제목이 비었거나 100자 초과, recruitId가 0 이하면 400 INVALID_REQUEST, 방장 회원이나 모집 글이 없으면
     * 404 NOT_FOUND입니다(숨김·취소된 글은 허용).
     * <p>
     * 모집 글은 방을 찾거나 만들기 전에 공유 잠금 읽기로 확인합니다. 지워진 모집 글로는 남아 있는 같은 키의 방도 얻지 못하고,
     * 잠금 순서는 모집 글 → 방 행으로 {@code ChatRoomService.openDirectRoom}과 같습니다. 승인처럼 호출한 트랜잭션이
     * 이미 모집 글을 배타 잠금했으면 같은 트랜잭션의 공유 잠금 요청은 기다리지 않고 바로 지나갑니다.
     *
     * @return 그룹방 ID
     */
    @Transactional
    public long createGroupRoom(long recruitId, String title, long ownerUserId) {
        if (recruitId <= 0 || title == null || title.isBlank() || title.length() > MAX_TITLE_LENGTH) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        requireUser(ownerUserId);
        if (!rooms.existsRecruitForShare(recruitId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        String key = ChatRoomKeys.group(recruitId);
        Long roomId = rooms.findIdByKey(key);
        if (roomId == null) {
            roomId = ChatRoomService.createRoom(ChatRoomWrite.builder().roomType(ChatRoomType.GROUP)
                    .recruitId(recruitId).title(title).roomKey(key).build(), rooms);
        }
        ChatRoom room = rooms.findByIdForUpdate(roomId)
                .orElseThrow(() -> new IllegalStateException("Group room is missing: " + key));
        if (support.addParticipant(room, ownerUserId)) {
            support.publishRoomUpdate(roomId, ownerUserId, null);
        }
        return roomId;
    }

    /**
     * 그룹방에 회원을 넣습니다. 이미 참여 중이면 아무것도 하지 않습니다. 새로 넣으면 커밋 후 그 회원의 채팅 목록에 방을 보냅니다.
     * 들어오기 전 메시지는 미읽음으로 세지 않습니다. 참여 안내 시스템 메시지가 필요하면 {@link #sendSystemMessage}를 따로 부릅니다.
     * 방이 없으면 404 NOT_FOUND, GROUP 방이 아니면 400 INVALID_REQUEST, 회원이 없으면 404 NOT_FOUND입니다.
     *
     * @return 새로 넣었으면 true, 이미 참여 중이면 false
     */
    @Transactional
    public boolean addParticipant(long roomId, long userId) {
        ChatRoom room = rooms.findByIdForUpdate(roomId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (room.getRoomType() != ChatRoomType.GROUP) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        requireUser(userId);
        boolean added = support.addParticipant(room, userId);
        if (added) {
            support.publishRoomUpdate(roomId, userId, null);
        }
        return added;
    }

    /**
     * 시스템 메시지(보낸 회원 없음)를 저장하고 커밋 후 방 구독자와 참여자 목록에 보냅니다. 읽기 전용 방에도 저장합니다.
     * 내용이 비었거나 1000자 초과면 400 INVALID_REQUEST, 방이 없으면 404 NOT_FOUND입니다.
     *
     * @return 저장한 메시지 ID
     */
    @Transactional
    public long sendSystemMessage(long roomId, String content) {
        if (content == null || content.isBlank() || content.length() > ChatMessageService.MAX_CONTENT_LENGTH) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        rooms.findByIdForUpdate(roomId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return support.saveMessage(ChatMessageWrite.builder().roomId(roomId).messageType(ChatMessageType.SYSTEM)
                .content(content).build());
    }

    /**
     * 모집 글의 그룹방에서 회원을 뺍니다(참여 신청 취소). {@code ChatRoomService.leave}의 GROUP 방 처리와 같이, 커밋 후
     * 그 회원의 구독을 끊고 "{닉네임}님이 나갔습니다." LEAVE 메시지를 남기며 방은 지우지 않습니다.
     * LEAVE는 방 구독자에게만 실시간으로 보내고, 미읽음 수와 채팅 목록의 마지막 메시지에는 넣지 않습니다.
     * 그룹방이 없거나 그 회원이 참여 중이 아니면 아무것도 하지 않습니다. recruitId가 0 이하면 400 INVALID_REQUEST입니다.
     * <p>
     * 그룹방은 일반 읽기로 찾으므로, 승인(그룹방 생성)과 겹치지 않도록 모집 글 행을 잠근 트랜잭션에서 부릅니다.
     * 참여 여부는 방 행을 배타 잠금한 뒤 참여자 삭제(최신 커밋 기준)로 판단합니다.
     *
     * @return 나가게 했으면 true, 그룹방이 없거나 참여 중이 아니었으면 false
     */
    @Transactional
    public boolean leaveGroupRoom(long recruitId, long userId) {
        if (recruitId <= 0) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        Long roomId = rooms.findIdByKey(ChatRoomKeys.group(recruitId));
        if (roomId == null) {
            return false;
        }
        ChatRoom room = rooms.findByIdForUpdate(roomId).orElse(null);
        if (room == null || room.getRoomType() != ChatRoomType.GROUP) {
            return false;
        }
        return support.leaveGroup(room, userId, users.findById(userId).map(User::getNickname).orElse(null));
    }

    /** 모집 글에 연결된 방 ID입니다(그룹방과 그 모집 글로 연 1:1 문의방). 모집 취소 알림을 보낼 방을 찾을 때 씁니다. */
    @Transactional(readOnly = true)
    public List<Long> findRoomIdsByRecruitId(long recruitId) {
        return rooms.findIdsByRecruitId(recruitId);
    }

    private void requireUser(long userId) {
        if (users.findById(userId).isEmpty()) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
    }
}
