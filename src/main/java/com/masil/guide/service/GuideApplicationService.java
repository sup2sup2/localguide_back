package com.masil.guide.service;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.masil.chat.dao.ChatParticipantDao;
import com.masil.chat.dao.ChatRoomDao;
import com.masil.chat.domain.ChatRoomKeys;
import com.masil.chat.service.ChatRoomCommandService;
import com.masil.chat.service.ChatRoomService;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.guide.dao.GuideApplicationDao;
import com.masil.guide.dao.GuideRecruitDao;
import com.masil.guide.dto.GuideApplicationRequest;
import com.masil.guide.dto.GuideApplicationResponse;
import com.masil.guide.dto.GuideApplicationRow;
import com.masil.guide.dto.GuideRecruitRow;
import com.masil.guide.dto.MyGuideApplicationResponse;

import lombok.RequiredArgsConstructor;

/**
 * 가이드 모집 참여 신청(F601)입니다. 상태는 PENDING(대기), APPROVED(승인), REJECTED(거절), CANCELED(신청자가 취소)입니다.
 * 상태를 바꾸는 요청은 모두 모집 글 행을 먼저 잠가, 동시에 승인해도 정원을 넘지 않습니다.
 */
@Service
@RequiredArgsConstructor
public class GuideApplicationService {
    static final int MAX_MESSAGE_LENGTH = 500;
    /** 채팅방 제목의 최대 길이입니다(ChatRoomCommandService.createGroupRoom). 모집 제목은 더 길 수 있습니다. */
    static final int MAX_ROOM_TITLE_LENGTH = 100;
    private static final String PENDING = "PENDING";
    private static final String APPROVED = "APPROVED";
    private static final String REJECTED = "REJECTED";
    private static final String CANCELED = "CANCELED";

    private final GuideApplicationDao applications;
    private final GuideRecruitDao recruits;
    private final GuideRecruitService recruitService;
    private final ChatRoomCommandService chatCommands;
    private final ChatRoomService chatRooms;
    private final ChatRoomDao rooms;
    private final ChatParticipantDao participants;

    /** 자기 글에는 신청할 수 없습니다. 스스로 취소했으면 다시 신청할 수 있고, 거절됐으면 다시 신청할 수 없습니다. */
    @Transactional
    public GuideApplicationResponse apply(long userId, long recruitId, GuideApplicationRequest request) {
        String message = message(request);
        GuideRecruitRow recruit = recruits.findRecruitForUpdate(recruitId, LocalDateTime.now())
                .filter(row -> row.isVisibleTo(userId)).orElseThrow(GuideApplicationService::notFound);
        if (recruit.getUserId() == userId) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        GuideApplicationRow existing = applications.findByUser(recruitId, userId).orElse(null);
        if (existing != null && !CANCELED.equals(existing.getStatus())) {
            throw new BusinessException(ErrorCode.ALREADY_APPLIED);
        }
        if (!GuideRecruitService.OPEN.equals(recruit.getStatus())) {
            throw new BusinessException(ErrorCode.RECRUIT_NOT_OPEN);
        }
        requireSeat(recruit);
        if (existing == null) {
            applications.insertApplication(recruitId, userId, message);
        } else {
            applications.reapply(existing.getApplicationId(), message);
        }
        return applications.findByUser(recruitId, userId).map(GuideApplicationResponse::from)
                .orElseThrow(GuideApplicationService::notFound);
    }

    /** 대기 중이거나 승인된 내 신청을 취소합니다. 승인된 신청이면 그룹 채팅방에서도 나갑니다. */
    @Transactional
    public void cancelMine(long userId, long recruitId) {
        // 글이 숨겨져도 신청자는 취소할 수 있습니다.
        recruits.findRecruitForUpdate(recruitId, LocalDateTime.now()).orElseThrow(GuideApplicationService::notFound);
        GuideApplicationRow application = applications.findByUser(recruitId, userId)
                .filter(row -> PENDING.equals(row.getStatus()) || APPROVED.equals(row.getStatus()))
                .orElseThrow(GuideApplicationService::notFound);
        applications.updateStatus(application.getApplicationId(), CANCELED);
        Long roomId = rooms.findIdByKey(ChatRoomKeys.group(recruitId));
        if (roomId != null && participants.exists(roomId, userId)) {
            chatRooms.leave(userId, roomId);
        }
    }

    /** 작성자만 볼 수 있습니다. 신청한 순서이고 취소·거절된 신청도 들어 있습니다. */
    @Transactional(readOnly = true)
    public List<GuideApplicationResponse> getApplications(long userId, long recruitId) {
        GuideRecruitRow recruit = recruits.findRecruit(recruitId, LocalDateTime.now())
                .filter(row -> row.isVisibleTo(userId)).orElseThrow(GuideApplicationService::notFound);
        if (recruit.getUserId() != userId) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return applications.findByRecruit(recruitId).stream().map(GuideApplicationResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public List<MyGuideApplicationResponse> findMine(long userId) {
        return applications.findMine(userId, LocalDateTime.now());
    }

    /**
     * 신청을 승인하고 모집 그룹 채팅방에 넣습니다. 방은 첫 승인 때 만듭니다.
     * READ COMMITTED로 실행합니다. 모집 글을 잠그기 전에 신청을 한 번 읽으므로, REPEATABLE READ에서는 잠금을 기다리는 사이
     * 커밋된 다른 승인이 보이지 않아 정원을 넘길 수 있습니다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public GuideApplicationResponse approve(long userId, long applicationId) {
        GuideRecruitRow recruit = lockRecruitOf(userId, applicationId);
        GuideApplicationRow application = requirePending(applicationId);
        requireSeat(recruit);
        // 채팅방에 넣을 때 신청한 회원 행이 공유 잠금됩니다. 탈퇴(회원 행 → 신청 행)와 순서가 같도록 신청 상태보다 먼저 합니다.
        long roomId = chatCommands.createGroupRoom(recruit.getRecruitId(), roomTitle(recruit.getTitle()), userId);
        if (chatCommands.addParticipant(roomId, application.getUserId())) {
            chatCommands.sendSystemMessage(roomId, application.getNickname() + "님이 참여했습니다.");
        }
        return changeStatus(applicationId, APPROVED);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public GuideApplicationResponse reject(long userId, long applicationId) {
        lockRecruitOf(userId, applicationId);
        requirePending(applicationId);
        return changeStatus(applicationId, REJECTED);
    }

    /** 신청이 달린 내 모집 글을 잠급니다. 취소했거나 모임이 지난 글이면 409 RECRUIT_NOT_OPEN입니다. */
    private GuideRecruitRow lockRecruitOf(long userId, long applicationId) {
        LocalDateTime now = LocalDateTime.now();
        long recruitId = applications.findById(applicationId).orElseThrow(GuideApplicationService::notFound)
                .getRecruitId();
        GuideRecruitRow recruit = recruitService.lockOwn(userId, recruitId, now);
        GuideRecruitService.requireActive(recruit, now);
        return recruit;
    }

    /** 모집 글을 잠근 뒤 다시 읽어, 그사이 취소되거나 처리된 신청을 걸러 냅니다. */
    private GuideApplicationRow requirePending(long applicationId) {
        GuideApplicationRow application = applications.findById(applicationId)
                .orElseThrow(GuideApplicationService::notFound);
        if (!PENDING.equals(application.getStatus())) {
            throw new BusinessException(ErrorCode.APPLICATION_NOT_PENDING);
        }
        return application;
    }

    private void requireSeat(GuideRecruitRow recruit) {
        if (applications.countApproved(recruit.getRecruitId()) >= recruit.getMaxParticipants()) {
            throw new BusinessException(ErrorCode.RECRUIT_FULL);
        }
    }

    private GuideApplicationResponse changeStatus(long applicationId, String status) {
        applications.updateStatus(applicationId, status);
        return applications.findById(applicationId).map(GuideApplicationResponse::from)
                .orElseThrow(GuideApplicationService::notFound);
    }

    /** 채팅방 제목 길이에 맞게 자릅니다. 이모지처럼 두 글자로 저장되는 문자의 가운데는 자르지 않습니다. */
    static String roomTitle(String title) {
        if (title.length() <= MAX_ROOM_TITLE_LENGTH) {
            return title;
        }
        int end = MAX_ROOM_TITLE_LENGTH - 1;
        return title.substring(0, Character.isHighSurrogate(title.charAt(end - 1)) ? end - 1 : end) + "…";
    }

    private static String message(GuideApplicationRequest request) {
        if (request == null || request.getMessage() == null || request.getMessage().isBlank()) {
            return null;
        }
        String message = request.getMessage().strip();
        if (message.codePointCount(0, message.length()) > MAX_MESSAGE_LENGTH) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        return message;
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND);
    }
}
