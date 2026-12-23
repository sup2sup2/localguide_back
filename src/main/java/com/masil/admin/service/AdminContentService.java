package com.masil.admin.service;

import java.time.LocalDateTime;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.masil.admin.dao.AdminDao;
import com.masil.admin.domain.AdminContentType;
import com.masil.admin.dto.AdminHiddenContentResponse;
import com.masil.admin.dto.AdminHideResponse;
import com.masil.admin.dto.AdminPageRequest;
import com.masil.admin.dto.AdminPageResponse;
import com.masil.chat.service.ChatRoomCommandService;
import com.masil.file.service.FileService;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.guide.dao.GuideRecruitDao;
import com.masil.guide.dto.GuideRecruitRow;
import com.masil.localpost.dao.CommentDao;
import com.masil.localpost.dao.LocalPostDao;
import com.masil.localpost.dto.CommentRow;
import com.masil.localpost.dto.LocalPostRow;
import com.masil.payment.service.PaymentRefundService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 관리자 콘텐츠 관리(F901): 추천 글(post)·모집 글(recruit)·댓글(comment)의 숨김·공개·영구 삭제와 숨긴 목록입니다.
 * 숨김 여부와 상관없이 다룰 수 있고, 없는 콘텐츠는 404 NOT_FOUND, 모르는 contentType은 400 INVALID_REQUEST입니다.
 * <p>
 * 잠금 순서는 각 기능의 작성자 수정·삭제와 같습니다. 추천 글·모집 글은 그 행을 먼저 잠그고, 댓글은 소속 글을 먼저 잠급니다
 * (CommentService와 같음). 모집 글 삭제는 모집 글 → 결제 → 채팅방 순서로 잠급니다(PaymentRefundService).
 * <p>
 * 추천 글 영구 삭제는 그 글 작성자의 탈퇴와 겹쳐도 차례로 처리됩니다. 탈퇴도 작성자의 글을 맨 먼저 잠급니다
 * (UserService.withdraw).
 * <p>
 * 모임이 지났거나 취소한 모집 글의 영구 삭제가 그 글 작성자의 탈퇴와 겹쳐도 드물게 교착이 날 수 있습니다. 탈퇴는 모임 전이면서
 * 취소하지 않은 글만 미리 잠그므로(GuideRecruitService.notifyWithdrawal) 이런 글은 잠그지 않고, 채팅 정리
 * (ChatWithdrawalService.handleWithdrawal)에서 작성자가 든 1:1 방(이 글로 연 문의방 포함)을 먼저 잠근 뒤 회원 행을 지울 때
 * CASCADE로 모집 글 행을 잠급니다. 이 메서드는 모집 글 행을 먼저 잠근 뒤 DELETE의 SET NULL 처리로 그 문의방 행을 잠급니다.
 * 이때도 MySQL이 한쪽을 되돌리므로 다시 시도하면 됩니다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminContentService {
    /** GuideRecruitService.CANCEL_MESSAGE와 같은 문구입니다(docs/features/users.md "회원 탈퇴 정책" 3번). */
    static final String CANCEL_MESSAGE = "모집이 취소되었습니다";
    static final String CANCELED = "CANCELED";

    private final AdminDao admin;
    private final LocalPostDao posts;
    private final CommentDao comments;
    private final GuideRecruitDao recruits;
    private final FileService files;
    private final PaymentRefundService refunds;
    private final ChatRoomCommandService chatRooms;

    /** 숨긴 콘텐츠 목록입니다. ID 내림차순(최근 작성순)입니다. */
    @Transactional(readOnly = true)
    public AdminPageResponse<AdminHiddenContentResponse> getHidden(String contentType, AdminPageRequest page) {
        AdminContentType type = AdminContentType.from(contentType);
        return AdminPageResponse.of(admin.findHiddenContents(type, page), page, admin.countHiddenContents(type));
    }

    /**
     * 숨김 상태를 hidden으로 맞춥니다. 이미 그 상태면 바꾸지 않고 그대로 돌려줍니다. 현재 값을 뒤집지 않으므로, 두 관리자가
     * 같은 글을 함께 숨겨도 다시 공개되지 않습니다. hidden이 null이면 400 INVALID_REQUEST입니다.
     * 추천 글의 수정 시각은 바꾸지 않습니다.
     */
    @Transactional
    public AdminHideResponse setHidden(long adminId, String contentType, long id, Boolean hidden) {
        AdminContentType type = AdminContentType.from(contentType);
        if (hidden == null) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        boolean changed = hidden != switch (type) {
            case POST -> lockPost(id).isHidden();
            case RECRUIT -> lockRecruit(id, LocalDateTime.now()).isHidden();
            case COMMENT -> lockComment(id).isHidden();
        };
        if (changed) {
            switch (type) {
                case POST -> admin.updatePostHidden(id, hidden);
                case RECRUIT -> admin.updateRecruitHidden(id, hidden);
                case COMMENT -> admin.updateCommentHidden(id, hidden);
            }
            log.info("Admin changed hidden: adminId={}, type={}, id={}, hidden={}", adminId, type, id, hidden);
        }
        return new AdminHideResponse(type.getPathValue(), Long.toString(id), hidden);
    }

    /**
     * 영구 삭제합니다.
     * <ul>
     *   <li>추천 글: 사진 파일을 삭제 대기로 표시하고 글을 지웁니다. 댓글·좋아요·사진 연결은 함께 지워집니다(작성자 삭제와 같음).</li>
     *   <li>댓글: 대댓글도 함께 지워집니다.</li>
     *   <li>모집 글: 모임 전이고 취소하지 않은 글이면 받은 참가비를 모두 환불하고, 연결된 채팅방(방 ID 오름차순)에
     *       "모집이 취소되었습니다"를 남긴 뒤 지웁니다. 사진 파일은 삭제 대기로 표시하고, 신청은 함께 지워지고 결제 기록과 채팅방은 남습니다.</li>
     * </ul>
     */
    @Transactional
    public void delete(long adminId, String contentType, long id) {
        AdminContentType type = AdminContentType.from(contentType);
        switch (type) {
            case POST -> {
                lockPost(id);
                files.markForDeletion(posts.findImageFileIds(id));
                posts.deletePost(id);
            }
            case RECRUIT -> {
                LocalDateTime now = LocalDateTime.now();
                GuideRecruitRow recruit = lockRecruit(id, now);
                // 잠금 조회의 status는 모임이 지난 OPEN 글을 CLOSED로 읽으므로 모임 일시를 직접 비교합니다.
                if (!CANCELED.equals(recruit.getStatus()) && recruit.getMeetingAt().isAfter(now)) {
                    refunds.refundRecruit(id);
                    chatRooms.findRoomIdsByRecruitId(id).stream().sorted()
                            .forEach(roomId -> chatRooms.sendSystemMessage(roomId, CANCEL_MESSAGE));
                }
                files.markForDeletion(recruits.findImageFileIds(id));
                admin.deleteRecruit(id);
            }
            case COMMENT -> {
                lockComment(id);
                comments.deleteComment(id);
            }
        }
        log.info("Admin deleted content: adminId={}, type={}, id={}", adminId, type, id);
    }

    private LocalPostRow lockPost(long postId) {
        return posts.findPostForUpdate(postId).orElseThrow(AdminContentService::notFound);
    }

    private GuideRecruitRow lockRecruit(long recruitId, LocalDateTime now) {
        return recruits.findRecruitForUpdate(recruitId, now).orElseThrow(AdminContentService::notFound);
    }

    /** 댓글의 소속 글을 잠근 뒤 댓글을 잠금 읽기로 다시 읽어 최신 값을 봅니다. 그사이 지워졌으면 404입니다. */
    private CommentRow lockComment(long commentId) {
        CommentRow comment = comments.findComment(commentId).orElseThrow(AdminContentService::notFound);
        posts.findPostForUpdate(comment.getPostId());
        return admin.findCommentForUpdate(commentId).orElseThrow(AdminContentService::notFound);
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND);
    }
}
