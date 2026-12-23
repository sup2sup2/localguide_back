package com.masil.localpost.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.localpost.dao.CommentDao;
import com.masil.localpost.dao.LocalPostDao;
import com.masil.localpost.dto.CommentCreate;
import com.masil.localpost.dto.CommentRequest;
import com.masil.localpost.dto.CommentResponse;
import com.masil.localpost.dto.CommentRow;
import com.masil.localpost.dto.LocalPostRow;

class CommentServiceTest {
    private static final long OWNER = 7L;
    private static final long WRITER = 8L;
    private static final long OTHER = 9L;
    private static final long POST = 100L;

    private CommentDao comments;
    private LocalPostDao posts;
    private CommentService service;

    @BeforeEach
    void setUp() {
        comments = mock(CommentDao.class);
        posts = mock(LocalPostDao.class);
        service = new CommentService(comments, posts);
        givenPost(false);
    }

    @Test
    void listNestsRepliesInWrittenOrder() {
        when(comments.findComments(POST)).thenReturn(List.of(row(1, WRITER, null, false), row(2, OTHER, null, false),
                row(3, OTHER, 1L, false), row(4, WRITER, 1L, false)));

        List<CommentResponse> result = service.getComments(WRITER, POST);

        assertThat(result).extracting(CommentResponse::getCommentId).containsExactly("1", "2");
        assertThat(result.get(0).getReplies()).extracting(CommentResponse::getCommentId).containsExactly("3", "4");
        assertThat(result.get(0).getReplies()).extracting(CommentResponse::getParentCommentId).containsOnly("1");
        assertThat(result.get(0).isDeletable()).isTrue();
        assertThat(result.get(0).getReplies().get(0).isDeletable()).isFalse();
        assertThat(result.get(1).getReplies()).isEmpty();
        assertThat(service.getComments(null, POST)).noneMatch(CommentResponse::isDeletable);
    }

    @Test
    void hiddenCommentIsOnlyVisibleToItsAuthorAndTakesItsReplies() {
        when(comments.findComments(POST)).thenReturn(List.of(row(1, WRITER, null, true), row(2, OTHER, 1L, false),
                row(3, OTHER, null, false), row(4, WRITER, 3L, true)));

        for (Long viewer : new Long[] {null, OTHER}) {
            List<CommentResponse> result = service.getComments(viewer, POST);
            assertThat(result).extracting(CommentResponse::getCommentId).containsExactly("3");
            assertThat(result.get(0).getReplies()).isEmpty();
        }
        List<CommentResponse> own = service.getComments(WRITER, POST);
        assertThat(own).extracting(CommentResponse::getCommentId).containsExactly("1", "3");
        assertThat(own.get(0).isHidden()).isTrue();
        assertThat(own.get(0).getReplies()).hasSize(1);
        assertThat(own.get(1).getReplies()).hasSize(1);
    }

    @Test
    void hiddenOrMissingPostIsNotFoundForOthers() {
        givenPost(true);

        assertError(() -> service.getComments(null, POST), ErrorCode.NOT_FOUND);
        assertError(() -> service.getComments(OTHER, POST), ErrorCode.NOT_FOUND);
        assertError(() -> service.create(OTHER, POST, request("댓글", null)), ErrorCode.NOT_FOUND);
        assertError(() -> service.getComments(OWNER, 404L), ErrorCode.NOT_FOUND);
        assertThat(service.getComments(OWNER, POST)).isEmpty();
        verify(comments, never()).insertComment(any());
    }

    @Test
    void createStoresStrippedCommentAndReplyAfterLockingPost() {
        doAnswer(call -> {
            ReflectionTestUtils.setField(call.<Object>getArgument(0), "commentId", 5L);
            return null;
        }).when(comments).insertComment(any());
        when(comments.findComment(1L)).thenReturn(Optional.of(row(1, OTHER, null, false)));

        assertThat(service.create(WRITER, POST, request("  좋아요 \n", 1L)).getCommentId()).isEqualTo("5");
        service.create(WRITER, POST, request("😀".repeat(1_000), null));

        ArgumentCaptor<CommentCreate> saved = ArgumentCaptor.forClass(CommentCreate.class);
        verify(comments, times(2)).insertComment(saved.capture());
        assertThat(saved.getAllValues().get(0).getContent()).isEqualTo("좋아요");
        assertThat(saved.getAllValues().get(0).getParentCommentId()).isEqualTo(1L);
        assertThat(saved.getAllValues().get(0).getUserId()).isEqualTo(WRITER);
        assertThat(saved.getAllValues().get(1).getParentCommentId()).isNull();
        var order = inOrder(posts, comments);
        order.verify(posts).findPostForUpdate(POST);
        order.verify(comments).findComment(1L);
        order.verify(comments).insertComment(any());
    }

    @Test
    void createRejectsInvalidContentAndParents() {
        CommentRow foreign = row(2, OTHER, null, false);
        ReflectionTestUtils.setField(foreign, "postId", 200L);
        when(comments.findComment(2L)).thenReturn(Optional.of(foreign));
        when(comments.findComment(3L)).thenReturn(Optional.of(row(3, OTHER, 1L, false)));
        when(comments.findComment(4L)).thenReturn(Optional.of(row(4, OTHER, null, true)));

        assertError(() -> service.create(WRITER, POST, null), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.create(WRITER, POST, request(null, null)), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.create(WRITER, POST, request("  ", null)), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.create(WRITER, POST, request("\u200B \u3164", null)), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.create(WRITER, POST, request("가".repeat(1_001), null)), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.create(WRITER, POST, request("없는 부모", 1L)), ErrorCode.NOT_FOUND);
        assertError(() -> service.create(WRITER, POST, request("다른 글", 2L)), ErrorCode.NOT_FOUND);
        assertError(() -> service.create(WRITER, POST, request("대대댓글", 3L)), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.create(WRITER, POST, request("숨김 부모", 4L)), ErrorCode.NOT_FOUND);
        verify(comments, never()).insertComment(any());
    }

    @Test
    void onlyTheAuthorDeletesAComment() {
        when(comments.findComment(1L)).thenReturn(Optional.of(row(1, WRITER, null, false)));
        when(comments.findComment(2L)).thenReturn(Optional.of(row(2, WRITER, null, true)));

        // 글 작성자도 남의 댓글은 지울 수 없습니다.
        assertError(() -> service.delete(OWNER, 1L), ErrorCode.FORBIDDEN);
        assertError(() -> service.delete(OTHER, 2L), ErrorCode.NOT_FOUND);
        assertError(() -> service.delete(OTHER, 3L), ErrorCode.NOT_FOUND);
        verify(comments, never()).deleteComment(anyLong());

        service.delete(WRITER, 2L);
        verify(comments).deleteComment(2L);
    }

    private void givenPost(boolean hidden) {
        LocalPostRow post = new LocalPostRow();
        ReflectionTestUtils.setField(post, "postId", POST);
        ReflectionTestUtils.setField(post, "userId", OWNER);
        ReflectionTestUtils.setField(post, "hidden", hidden);
        when(posts.findPost(POST)).thenReturn(Optional.of(post));
        when(posts.findPostForUpdate(POST)).thenReturn(Optional.of(post));
    }

    private static CommentRequest request(String content, Long parentCommentId) {
        CommentRequest request = new CommentRequest();
        ReflectionTestUtils.setField(request, "content", content);
        ReflectionTestUtils.setField(request, "parentCommentId", parentCommentId);
        return request;
    }

    private static CommentRow row(long id, long userId, Long parentId, boolean hidden) {
        CommentRow row = new CommentRow();
        ReflectionTestUtils.setField(row, "commentId", id);
        ReflectionTestUtils.setField(row, "postId", POST);
        ReflectionTestUtils.setField(row, "userId", userId);
        ReflectionTestUtils.setField(row, "parentCommentId", parentId);
        ReflectionTestUtils.setField(row, "hidden", hidden);
        return row;
    }

    private static void assertError(ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(code);
    }
}
