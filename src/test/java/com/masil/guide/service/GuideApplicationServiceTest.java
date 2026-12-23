package com.masil.guide.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.Optional;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.chat.service.ChatRoomCommandService;
import com.masil.content.dao.RegionDao;
import com.masil.course.service.CourseService;
import com.masil.file.service.FileService;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.guide.dao.GuideApplicationDao;
import com.masil.guide.dao.GuideRecruitDao;
import com.masil.guide.dto.GuideApplicationRequest;
import com.masil.guide.dto.GuideApplicationRow;
import com.masil.guide.dto.GuideRecruitRow;
import com.masil.payment.service.PaymentRefundService;
import com.masil.verification.service.LocalVerificationQueryService;

class GuideApplicationServiceTest {
    private static final long GUIDE = 7L;
    private static final long USER = 8L;
    private static final long RECRUIT = 100L;
    private static final long APPLICATION = 200L;
    private static final long ROOM = 300L;

    private GuideApplicationDao applications;
    private GuideRecruitDao recruits;
    private ChatRoomCommandService chatCommands;
    private PaymentRefundService refunds;
    private GuideApplicationService service;

    @BeforeEach
    void setUp() {
        applications = mock(GuideApplicationDao.class);
        recruits = mock(GuideRecruitDao.class);
        chatCommands = mock(ChatRoomCommandService.class);
        refunds = mock(PaymentRefundService.class);
        var recruitService = new GuideRecruitService(recruits, applications, mock(CourseService.class),
                mock(RegionDao.class), mock(LocalVerificationQueryService.class), chatCommands, refunds,
                mock(FileService.class));
        service = new GuideApplicationService(applications, recruits, recruitService, chatCommands, refunds);
    }

    @Test
    void approveJoinsRoomAndAnnouncesBeforeChangingStatus() {
        givenRecruit("OPEN", LocalDateTime.now().plusDays(1));
        givenApplication("PENDING");
        when(chatCommands.createGroupRoom(RECRUIT, "모임", GUIDE)).thenReturn(ROOM);
        when(chatCommands.addParticipant(ROOM, USER)).thenReturn(true);

        service.approve(GUIDE, APPLICATION);

        var order = inOrder(recruits, applications, chatCommands);
        order.verify(recruits).findRecruitForUpdate(eq(RECRUIT), any());
        order.verify(applications).findLatestById(APPLICATION);
        order.verify(chatCommands).addParticipant(ROOM, USER);
        order.verify(chatCommands).sendSystemMessage(ROOM, "여행자님이 참여했습니다.");
        order.verify(applications).updateStatus(APPLICATION, "APPROVED");
    }

    @Test
    void approveIsRefusedWhenFullHandledCanceledOrPast() {
        givenRecruit("CLOSED", LocalDateTime.now().plusDays(1));
        givenApplication("PENDING");
        when(applications.countApproved(RECRUIT)).thenReturn(2);
        assertError(() -> service.approve(GUIDE, APPLICATION), ErrorCode.RECRUIT_FULL);
        givenApplication("CANCELED");
        assertError(() -> service.approve(GUIDE, APPLICATION), ErrorCode.APPLICATION_NOT_PENDING);
        assertError(() -> service.approve(USER, APPLICATION), ErrorCode.FORBIDDEN);
        givenRecruit("CANCELED", LocalDateTime.now().plusDays(1));
        assertError(() -> service.approve(GUIDE, APPLICATION), ErrorCode.RECRUIT_NOT_OPEN);
        givenRecruit("CLOSED", LocalDateTime.now().minusMinutes(1));
        assertError(() -> service.reject(GUIDE, APPLICATION), ErrorCode.RECRUIT_NOT_OPEN);
        verifyNoInteractions(chatCommands);
        verify(applications, never()).updateStatus(anyLong(), anyString());
    }

    @Test
    void cancelLeavesRoomAndRefundsOnlyBeforeTheMeeting() {
        givenApplication("APPROVED");

        // 모임이 시작했으면 돌려주지 않습니다.
        givenRecruit("OPEN", LocalDateTime.now().minusMinutes(1));
        service.cancelMine(USER, RECRUIT);
        verify(refunds, never()).refundApplication(anyLong());
        verify(chatCommands).leaveGroupRoom(RECRUIT, USER);

        givenRecruit("OPEN", LocalDateTime.now().plusDays(1));
        service.cancelMine(USER, RECRUIT);
        verify(refunds).refundApplication(APPLICATION);
    }

    @Test
    void messageIsLimitedTo500Characters() {
        givenRecruit("OPEN", LocalDateTime.now().plusDays(1));
        var request = new GuideApplicationRequest();
        ReflectionTestUtils.setField(request, "message", "가".repeat(501));
        assertError(() -> service.apply(USER, RECRUIT, request), ErrorCode.INVALID_REQUEST);
        verify(applications, never()).insertApplication(anyLong(), anyLong(), any());
    }

    @Test
    void messageWithNothingToSeeIsTreatedAsNoMessage() {
        givenRecruit("OPEN", LocalDateTime.now().plusDays(1));
        var request = new GuideApplicationRequest();
        ReflectionTestUtils.setField(request, "message", "\u200B \u3164");

        // 가짜 DAO에는 저장한 신청이 없어, 저장한 뒤 다시 읽을 때 NOT_FOUND로 끝납니다.
        assertError(() -> service.apply(USER, RECRUIT, request), ErrorCode.NOT_FOUND);

        verify(applications).insertApplication(RECRUIT, USER, null);
    }

    @Test
    void longRecruitTitleIsShortenedForTheRoomWithoutBreakingEmoji() {
        assertThat(GuideApplicationService.roomTitle("가".repeat(100))).hasSize(100).doesNotContain("…");
        assertThat(GuideApplicationService.roomTitle("가".repeat(101))).hasSize(100).endsWith("가…");
        assertThat(GuideApplicationService.roomTitle("가".repeat(98) + "😀가")).isEqualTo("가".repeat(98) + "…");
    }

    private void givenRecruit(String status, LocalDateTime meetingAt) {
        var row = new GuideRecruitRow();
        ReflectionTestUtils.setField(row, "recruitId", RECRUIT);
        ReflectionTestUtils.setField(row, "userId", GUIDE);
        ReflectionTestUtils.setField(row, "title", "모임");
        ReflectionTestUtils.setField(row, "status", status);
        ReflectionTestUtils.setField(row, "meetingAt", meetingAt);
        ReflectionTestUtils.setField(row, "maxParticipants", 2);
        when(recruits.findRecruitForUpdate(eq(RECRUIT), any())).thenReturn(Optional.of(row));
    }

    private void givenApplication(String status) {
        var row = new GuideApplicationRow();
        ReflectionTestUtils.setField(row, "applicationId", APPLICATION);
        ReflectionTestUtils.setField(row, "recruitId", RECRUIT);
        ReflectionTestUtils.setField(row, "userId", USER);
        ReflectionTestUtils.setField(row, "nickname", "여행자");
        ReflectionTestUtils.setField(row, "status", status);
        when(applications.findById(APPLICATION)).thenReturn(Optional.of(row));
        when(applications.findLatestById(APPLICATION)).thenReturn(Optional.of(row));
        when(applications.findByUser(RECRUIT, USER)).thenReturn(Optional.of(row));
    }

    private static void assertError(ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(code));
    }
}
