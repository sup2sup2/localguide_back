package com.masil.guide.service;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.masil.chat.service.ChatRoomCommandService;
import com.masil.content.dao.RegionDao;
import com.masil.course.service.CourseService;
import com.masil.file.domain.FileDomainType;
import com.masil.file.domain.ImageChanges;
import com.masil.file.service.FileService;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.global.text.VisibleText;
import com.masil.guide.dao.GuideApplicationDao;
import com.masil.guide.dao.GuideRecruitDao;
import com.masil.guide.dto.GuideApplicationResponse;
import com.masil.guide.dto.GuideRecruitIdResponse;
import com.masil.guide.dto.GuideRecruitImageResponse;
import com.masil.guide.dto.GuideRecruitImageRow;
import com.masil.guide.dto.GuideRecruitItem;
import com.masil.guide.dto.GuideRecruitPageResponse;
import com.masil.guide.dto.GuideRecruitRequest;
import com.masil.guide.dto.GuideRecruitResponse;
import com.masil.guide.dto.GuideRecruitRow;
import com.masil.guide.dto.GuideRecruitSearchCondition;
import com.masil.guide.dto.GuideRecruitWrite;
import com.masil.payment.service.PaymentRefundService;
import com.masil.verification.service.LocalVerificationQueryService;

import lombok.RequiredArgsConstructor;

/**
 * 가이드 모집 글(F601)입니다. 상태는 OPEN(모집 중), CLOSED(마감), CANCELED(취소)입니다.
 * 모임 일시가 지난 OPEN 글은 마감으로 봅니다. 숨김 글은 작성자에게만 보이고, 남에게는 글이 없는 것처럼 404입니다.
 */
@Service
@RequiredArgsConstructor
public class GuideRecruitService {
    static final String OPEN = "OPEN";
    static final String CLOSED = "CLOSED";
    static final String CANCELED = "CANCELED";
    /** docs/features/users.md "회원 탈퇴 정책" 3번과 모집 취소 API가 정한 문구입니다. */
    static final String CANCEL_MESSAGE = "모집이 취소되었습니다";
    static final int MAX_DESCRIPTION_LENGTH = 10_000;
    static final int MAX_PARTICIPANTS = 100;
    static final int MAX_FEE = 10_000_000;
    static final int MAX_MEETING_YEARS = 1;
    static final int MAX_IMAGES = 10;

    private final GuideRecruitDao recruits;
    private final GuideApplicationDao applications;
    private final CourseService courses;
    private final RegionDao regions;
    private final LocalVerificationQueryService verifications;
    private final ChatRoomCommandService chatRooms;
    private final PaymentRefundService refunds;
    private final FileService files;

    /** 최신순입니다. 지역 마스터에 없는 regionCode는 400 INVALID_PAGE_REQUEST입니다. */
    @Transactional(readOnly = true)
    public GuideRecruitPageResponse getRecruits(GuideRecruitSearchCondition condition) {
        String sido = condition.getSidoCode();
        String sigungu = condition.getSigunguCode();
        if (sido != null && !(sigungu == null ? regions.existsSido(sido) : regions.existsSigungu(sido, sigungu))) {
            throw new BusinessException(ErrorCode.INVALID_PAGE_REQUEST);
        }
        LocalDateTime now = LocalDateTime.now();
        List<GuideRecruitItem> content = withImages(recruits.findRecruits(condition, now));
        long total = recruits.countRecruits(condition, now);
        return new GuideRecruitPageResponse(content, condition.getPage(), condition.getSize(), total,
                Math.ceilDiv(total, condition.getSize()));
    }

    @Transactional(readOnly = true)
    public List<GuideRecruitItem> findMine(long userId) {
        return withImages(recruits.findMine(userId, LocalDateTime.now()));
    }

    /** 글마다 따로 읽지 않도록 목록에 있는 글의 사진을 한 번에 읽어 나눠 담습니다. */
    private List<GuideRecruitItem> withImages(List<GuideRecruitItem> items) {
        if (items.isEmpty()) {
            return items;
        }
        Map<String, List<GuideRecruitImageResponse>> images = recruits
                .findImages(items.stream().map(GuideRecruitItem::getRecruitId).toList()).stream()
                .collect(Collectors.groupingBy(GuideRecruitImageRow::getRecruitId,
                        Collectors.mapping(row -> GuideRecruitImageResponse.from(row.getFileId()), Collectors.toList())));
        items.forEach(item -> item.setImages(images.getOrDefault(item.getRecruitId(), List.of())));
        return items;
    }

    /** viewerId는 로그인하지 않았으면 null입니다. */
    @Transactional(readOnly = true)
    public GuideRecruitResponse get(Long viewerId, long recruitId) {
        GuideRecruitRow recruit = recruits.findRecruit(recruitId, LocalDateTime.now())
                .filter(row -> row.isVisibleTo(viewerId)).orElseThrow(GuideRecruitService::notFound);
        return GuideRecruitResponse.builder()
                .recruitId(Long.toString(recruit.getRecruitId()))
                .guideId(Long.toString(recruit.getUserId()))
                .nickname(recruit.getNickname())
                .editable(viewerId != null && viewerId == recruit.getUserId())
                .hidden(recruit.isHidden())
                .regionCode(recruit.getRegionCode())
                .regionName(recruit.getRegionName())
                .title(recruit.getTitle())
                .description(recruit.getDescription())
                .meetingAt(recruit.getMeetingAt())
                .meetingPlace(recruit.getMeetingPlace())
                .maxParticipants(recruit.getMaxParticipants())
                .approvedCount(applications.countApproved(recruitId))
                .feeAmount(recruit.getFeeAmount())
                .status(recruit.getStatus())
                .images(recruits.findImageFileIds(recruitId).stream().map(GuideRecruitImageResponse::from).toList())
                .course(recruit.getCourseId() == null ? null : courses.get(viewerId, recruit.getCourseId()))
                .myApplication(viewerId == null ? null : applications.findByUser(recruitId, viewerId)
                        .map(GuideApplicationResponse::from).orElse(null))
                .createdAt(recruit.getCreatedAt())
                .updatedAt(recruit.getUpdatedAt())
                .build();
    }

    /**
     * 인증한 시/군/구에만 쓸 수 있습니다. 인증이 없거나 만료됐거나 다른 지역이면 403 LOCAL_VERIFICATION_REQUIRED입니다.
     * READ COMMITTED로 실행합니다. REPEATABLE READ에서는 파일 잠금을 기다리는 사이 다른 글에 붙은 사진이 보이지 않고,
     * 사진 행을 고치거나 지울 때 이웃 글이 들어갈 자리까지 잠겨 동시에 저장하는 글끼리 교착합니다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public GuideRecruitIdResponse create(long userId, GuideRecruitRequest request) {
        if (request == null || request.getRegionCode() == null) {
            throw invalid();
        }
        verifications.requireVerified(userId, request.getRegionCode());
        GuideRecruitWrite recruit = toWrite(request);
        requireUpcoming(recruit.getMeetingAt(), LocalDateTime.now());
        requireOwnCourse(userId, recruit);
        recruits.insertRecruit(userId, request.getRegionCode(), recruit);
        replaceImages(userId, recruit.getRecruitId(), request.getFileIds());
        return new GuideRecruitIdResponse(Long.toString(recruit.getRecruitId()));
    }

    /**
     * 지역을 뺀 내용을 통째로 바꿉니다. 인증이 만료되어도 수정할 수 있고, 취소했거나 모임이 시작한 글은 수정할 수 없습니다.
     * 시작한 모임을 다시 미래로 옮기면 받은 참가비가 옛 일정으로 정산되어 환불되지 않고, 같은 신청으로 두 번 결제될 수 있습니다.
     * 승인된 참여자가 있으면 모임 일시·장소·참가비를 바꾸거나 정원을 승인 인원보다 줄일 수 없습니다(409 RECRUIT_EDIT_RESTRICTED).
     * 등록과 같은 이유로 READ COMMITTED로 실행합니다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public GuideRecruitResponse update(long userId, long recruitId, GuideRecruitRequest request) {
        LocalDateTime now = LocalDateTime.now();
        GuideRecruitRow current = lockOwn(userId, recruitId, now);
        if (request == null
                || (request.getRegionCode() != null && !request.getRegionCode().equals(current.getRegionCode()))) {
            throw invalid();
        }
        requireActive(current, now);
        GuideRecruitWrite recruit = toWrite(request);
        boolean sameTime = recruit.getMeetingAt().equals(current.getMeetingAt());
        if (!sameTime) {
            requireUpcoming(recruit.getMeetingAt(), now);
        }
        int approved = applications.countApproved(recruitId);
        if (approved > 0 && (!sameTime || !recruit.getMeetingPlace().equals(current.getMeetingPlace())
                || recruit.getFeeAmount() != current.getFeeAmount() || recruit.getMaxParticipants() < approved)) {
            throw new BusinessException(ErrorCode.RECRUIT_EDIT_RESTRICTED);
        }
        requireOwnCourse(userId, recruit);
        replaceImages(userId, recruitId, request.getFileIds());
        recruits.updateRecruit(recruitId, recruit);
        return get(userId, recruitId);
    }

    /** 새 신청을 막습니다. 이미 받은 신청은 마감한 뒤에도 모임 전까지 승인·거절할 수 있습니다. */
    @Transactional
    public GuideRecruitResponse close(long userId, long recruitId) {
        if (!OPEN.equals(lockOwn(userId, recruitId, LocalDateTime.now()).getStatus())) {
            throw notOpen();
        }
        recruits.updateStatus(recruitId, CLOSED);
        return get(userId, recruitId);
    }

    /** 모임 전에만 취소할 수 있습니다. 받은 참가비를 모두 환불하고, 연결된 채팅방(그룹방, 이 글로 연 1:1 문의방)에 취소를 알립니다. */
    @Transactional
    public GuideRecruitResponse cancel(long userId, long recruitId) {
        LocalDateTime now = LocalDateTime.now();
        requireActive(lockOwn(userId, recruitId, now), now);
        recruits.updateStatus(recruitId, CANCELED);
        refunds.refundCanceledRecruit(recruitId);
        notifyCanceled(recruitId);
        return get(userId, recruitId);
    }

    /**
     * 탈퇴하는 회원의 모임 전 모집 글에 연결된 채팅방에 취소를 알리고 받은 참가비를 환불합니다.
     * 이 회원이 다른 모집에 낸 참가비도 모임 전이면 환불합니다. 글과 신청은 회원 행을 지울 때 함께 지워지고 결제 기록은 남습니다.
     * 채팅방을 잠그므로 {@code ChatWithdrawalService.handleWithdrawal}과 회원 행 잠금보다 먼저 부릅니다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void notifyWithdrawal(long userId) {
        LocalDateTime now = LocalDateTime.now();
        recruits.findUpcomingIdsByUserForUpdate(userId, now).forEach(recruitId -> {
            refunds.refundRecruitOfWithdrawnGuide(recruitId);
            notifyCanceled(recruitId);
        });
        refunds.refundWithdrawal(userId, now);
    }

    private void notifyCanceled(long recruitId) {
        chatRooms.findRoomIdsByRecruitId(recruitId).stream().sorted()
                .forEach(roomId -> chatRooms.sendSystemMessage(roomId, CANCEL_MESSAGE));
    }

    /** 작성자의 모집 글을 잠급니다. 남의 글은 공개 중이면 403, 숨김이면 있다는 것도 알리지 않도록 404입니다. */
    GuideRecruitRow lockOwn(long userId, long recruitId, LocalDateTime now) {
        GuideRecruitRow recruit = recruits.findRecruitForUpdate(recruitId, now)
                .filter(row -> row.isVisibleTo(userId)).orElseThrow(GuideRecruitService::notFound);
        if (recruit.getUserId() != userId) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return recruit;
    }

    /** 취소하지 않았고 모임 전이어야 합니다. 마감한 글도 됩니다. */
    static void requireActive(GuideRecruitRow recruit, LocalDateTime now) {
        if (CANCELED.equals(recruit.getStatus()) || !recruit.getMeetingAt().isAfter(now)) {
            throw notOpen();
        }
    }

    /** 현재보다 뒤이고 1년 안이어야 합니다. 연도를 잘못 넣은 글이 저장되면 정산 예정일을 계산할 수 없습니다. */
    private static void requireUpcoming(LocalDateTime meetingAt, LocalDateTime now) {
        if (!meetingAt.isAfter(now) || meetingAt.isAfter(now.plusYears(MAX_MEETING_YEARS))) {
            throw invalid();
        }
    }

    /** 사진 목록을 요청 순서대로 바꾸고, 빠진 사진은 파일까지 지웁니다. fileIds가 null이면 사진을 그대로 둡니다. */
    private void replaceImages(long userId, long recruitId, List<Long> fileIds) {
        if (fileIds == null) {
            return;
        }
        if (fileIds.size() > MAX_IMAGES) {
            throw invalid();
        }
        // requireUsable이 파일 행을 잠그므로, 같은 파일을 두 글에 동시에 붙이는 요청은 차례로 처리됩니다.
        files.requireUsable(fileIds, userId, FileDomainType.GUIDE_RECRUIT);
        if (!fileIds.isEmpty() && recruits.existsImageOfOtherRecruit(recruitId, fileIds)) {
            throw invalid();
        }
        ImageChanges changes = new ImageChanges(recruits.findImageOrders(recruitId), fileIds);
        if (!changes.getRemoved().isEmpty()) {
            files.markForDeletion(changes.getRemoved());
            recruits.deleteImages(recruitId, changes.getRemoved());
        }
        if (!changes.getMoved().isEmpty()) {
            recruits.updateImageOrders(recruitId, changes.getMoved());
        }
        if (!changes.getAdded().isEmpty()) {
            recruits.insertImages(recruitId, changes.getAdded());
        }
    }

    private void requireOwnCourse(long userId, GuideRecruitWrite recruit) {
        if (recruit.getCourseId() != null) {
            courses.requireOwn(userId, recruit.getCourseId());
        }
    }

    // ---- 요청 검증·변환 (형식이 틀리면 400 INVALID_REQUEST) ----

    private static GuideRecruitWrite toWrite(GuideRecruitRequest request) {
        if (request.getMeetingAt() == null || request.getMaxParticipants() == null) {
            throw invalid();
        }
        return GuideRecruitWrite.builder()
                .courseId(request.getCourseId())
                .title(text(request.getTitle(), 150))
                .description(text(request.getDescription(), MAX_DESCRIPTION_LENGTH))
                .meetingAt(request.getMeetingAt().truncatedTo(ChronoUnit.SECONDS))
                .meetingPlace(text(request.getMeetingPlace(), 200))
                .maxParticipants(range(request.getMaxParticipants(), 1, MAX_PARTICIPANTS))
                .feeAmount(request.getFeeAmount() == null ? 0 : range(request.getFeeAmount(), 0, MAX_FEE))
                .build();
    }

    private static int range(int value, int min, int max) {
        if (value < min || value > max) {
            throw invalid();
        }
        return value;
    }

    private static String text(String value, int max) {
        String stripped = value == null ? "" : value.strip();
        if (VisibleText.isBlank(stripped) || stripped.codePointCount(0, stripped.length()) > max) {
            throw invalid();
        }
        return stripped;
    }

    private static BusinessException invalid() {
        return new BusinessException(ErrorCode.INVALID_REQUEST);
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND);
    }

    private static BusinessException notOpen() {
        return new BusinessException(ErrorCode.RECRUIT_NOT_OPEN);
    }
}
