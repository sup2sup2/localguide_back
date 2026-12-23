package com.masil.admin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.admin.dao.AdminDao;
import com.masil.admin.dto.AdminHideResponse;
import com.masil.admin.dto.AdminPageRequest;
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

class AdminContentServiceTest {
    private static final long ADMIN = 1L;

    private AdminDao admin;
    private LocalPostDao posts;
    private CommentDao comments;
    private GuideRecruitDao recruits;
    private FileService files;
    private PaymentRefundService refunds;
    private ChatRoomCommandService chatRooms;
    private AdminContentService service;

    @BeforeEach
    void setUp() {
        admin = mock(AdminDao.class);
        posts = mock(LocalPostDao.class);
        comments = mock(CommentDao.class);
        recruits = mock(GuideRecruitDao.class);
        files = mock(FileService.class);
        refunds = mock(PaymentRefundService.class);
        chatRooms = mock(ChatRoomCommandService.class);
        service = new AdminContentService(admin, posts, comments, recruits, files, refunds, chatRooms);
    }

    @Test
    void setsRequestedStateAfterLockingTheRow() {
        when(posts.findPostForUpdate(10L)).thenReturn(Optional.of(post(10L, false)));
        AdminHideResponse hidden = service.setHidden(ADMIN, "post", 10L, true);
        assertThat(hidden.getContentType()).isEqualTo("post");
        assertThat(hidden.getId()).isEqualTo("10");
        assertThat(hidden.isHidden()).isTrue();
        var order = inOrder(posts, admin);
        order.verify(posts).findPostForUpdate(10L);
        order.verify(admin).updatePostHidden(10L, true);

        when(recruits.findRecruitForUpdate(eq(20L), any())).thenReturn(Optional.of(
                recruit(20L, "OPEN", LocalDateTime.now().plusDays(1), true)));
        assertThat(service.setHidden(ADMIN, "recruit", 20L, false).isHidden()).isFalse();
        verify(admin).updateRecruitHidden(20L, false);
    }

    @Test
    void contentAlreadyInRequestedStateIsLeftAlone() {
        when(posts.findPostForUpdate(10L)).thenReturn(Optional.of(post(10L, true)));
        when(posts.findPostForUpdate(11L)).thenReturn(Optional.of(post(11L, false)));
        assertThat(service.setHidden(ADMIN, "post", 10L, true).isHidden()).isTrue();
        assertThat(service.setHidden(ADMIN, "post", 11L, false).isHidden()).isFalse();
        verifyNoInteractions(admin);
    }

    @Test
    void commentLocksPostFirstThenReadsCommentWithLock() {
        when(comments.findComment(30L)).thenReturn(Optional.of(comment(30L, 10L, true)));
        when(admin.findCommentForUpdate(30L)).thenReturn(Optional.of(comment(30L, 10L, false)));
        // 잠그는 사이에 다른 관리자가 공개했으면 잠근 뒤의 값과 비교합니다.
        assertThat(service.setHidden(ADMIN, "comment", 30L, true).isHidden()).isTrue();
        var order = inOrder(comments, posts, admin);
        order.verify(comments).findComment(30L);
        order.verify(posts).findPostForUpdate(10L);
        order.verify(admin).findCommentForUpdate(30L);
        order.verify(admin).updateCommentHidden(30L, true);
    }

    @Test
    void unknownTypeIsInvalidAndMissingContentIsNotFound() {
        assertError(() -> service.setHidden(ADMIN, "POST", 1L, true), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.setHidden(ADMIN, "post", 1L, null), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.delete(ADMIN, "course", 1L), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.getHidden("course", AdminPageRequest.of(1, 12)), ErrorCode.INVALID_REQUEST);
        verifyNoInteractions(admin, posts, comments, recruits, files, refunds, chatRooms);

        when(posts.findPostForUpdate(anyLong())).thenReturn(Optional.empty());
        when(recruits.findRecruitForUpdate(anyLong(), any())).thenReturn(Optional.empty());
        when(comments.findComment(anyLong())).thenReturn(Optional.empty());
        for (String type : List.of("post", "recruit", "comment")) {
            assertError(() -> service.setHidden(ADMIN, type, 99L, true), ErrorCode.NOT_FOUND);
            assertError(() -> service.delete(ADMIN, type, 99L), ErrorCode.NOT_FOUND);
        }
        verifyNoInteractions(admin, files, refunds, chatRooms);
        verify(posts, never()).deletePost(anyLong());
        verify(comments, never()).deleteComment(anyLong());
    }

    @Test
    void deletingCommentRemovedWhileLockingIsNotFound() {
        when(comments.findComment(30L)).thenReturn(Optional.of(comment(30L, 10L, false)));
        when(admin.findCommentForUpdate(30L)).thenReturn(Optional.empty());
        assertError(() -> service.delete(ADMIN, "comment", 30L), ErrorCode.NOT_FOUND);
        verify(comments, never()).deleteComment(anyLong());
    }

    @Test
    void deletePostMarksImagesBeforeDeleting() {
        when(posts.findPostForUpdate(10L)).thenReturn(Optional.of(post(10L, true)));
        when(posts.findImageFileIds(10L)).thenReturn(List.of(5L, 6L));
        service.delete(ADMIN, "post", 10L);
        var order = inOrder(posts, files);
        order.verify(posts).findPostForUpdate(10L);
        order.verify(posts).findImageFileIds(10L);
        order.verify(files).markForDeletion(List.of(5L, 6L));
        order.verify(posts).deletePost(10L);
    }

    @Test
    void deleteCommentLocksPostFirst() {
        when(comments.findComment(30L)).thenReturn(Optional.of(comment(30L, 10L, true)));
        when(admin.findCommentForUpdate(30L)).thenReturn(Optional.of(comment(30L, 10L, true)));
        service.delete(ADMIN, "comment", 30L);
        var order = inOrder(comments, posts, admin);
        order.verify(comments).findComment(30L);
        order.verify(posts).findPostForUpdate(10L);
        order.verify(admin).findCommentForUpdate(30L);
        order.verify(comments).deleteComment(30L);
    }

    @Test
    void deleteUpcomingRecruitRefundsThenNotifiesRoomsInIdOrderThenDeletes() {
        when(recruits.findRecruitForUpdate(eq(20L), any())).thenReturn(Optional.of(
                recruit(20L, "CLOSED", LocalDateTime.now().plusDays(1), true)));
        when(chatRooms.findRoomIdsByRecruitId(20L)).thenReturn(List.of(9L, 3L));
        when(recruits.findImageFileIds(20L)).thenReturn(List.of(5L, 6L));

        service.delete(ADMIN, "recruit", 20L);

        // 모집 글 → 결제 → 채팅방 → 사진 파일 순서로 잠급니다.
        var order = inOrder(recruits, refunds, chatRooms, files, admin);
        order.verify(recruits).findRecruitForUpdate(eq(20L), any());
        order.verify(refunds).refundRecruit(20L);
        order.verify(chatRooms).findRoomIdsByRecruitId(20L);
        order.verify(chatRooms).sendSystemMessage(3L, "모집이 취소되었습니다");
        order.verify(chatRooms).sendSystemMessage(9L, "모집이 취소되었습니다");
        order.verify(files).markForDeletion(List.of(5L, 6L));
        order.verify(admin).deleteRecruit(20L);
    }

    @Test
    void deletePastOrCanceledRecruitOnlyDeletes() {
        when(recruits.findRecruitForUpdate(eq(20L), any())).thenReturn(Optional.of(
                recruit(20L, "CLOSED", LocalDateTime.now().minusMinutes(1), false)));
        when(recruits.findRecruitForUpdate(eq(21L), any())).thenReturn(Optional.of(
                recruit(21L, "CANCELED", LocalDateTime.now().plusDays(1), false)));
        when(recruits.findImageFileIds(20L)).thenReturn(List.of(5L));

        service.delete(ADMIN, "recruit", 20L);
        service.delete(ADMIN, "recruit", 21L);

        verify(files).markForDeletion(List.of(5L));
        verify(admin).deleteRecruit(20L);
        verify(admin).deleteRecruit(21L);
        verifyNoInteractions(refunds);
        verify(chatRooms, never()).sendSystemMessage(anyLong(), anyString());
        verify(admin, never()).updateRecruitHidden(anyLong(), anyBoolean());
    }

    private static LocalPostRow post(long postId, boolean hidden) {
        return fill(new LocalPostRow(), Map.of("postId", postId, "userId", 2L, "hidden", hidden));
    }

    private static CommentRow comment(long commentId, long postId, boolean hidden) {
        return fill(new CommentRow(), Map.of("commentId", commentId, "postId", postId, "userId", 2L,
                "hidden", hidden));
    }

    private static GuideRecruitRow recruit(long recruitId, String status, LocalDateTime meetingAt, boolean hidden) {
        return fill(new GuideRecruitRow(), Map.of("recruitId", recruitId, "userId", 2L, "status", status,
                "meetingAt", meetingAt, "hidden", hidden));
    }

    private static <T> T fill(T row, Map<String, Object> values) {
        values.forEach((field, value) -> ReflectionTestUtils.setField(row, field, value));
        return row;
    }

    private static void assertError(ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(code));
    }
}
