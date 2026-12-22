package com.masil.localpost.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.localpost.dao.LikeDao;
import com.masil.localpost.dao.LocalPostDao;
import com.masil.localpost.dto.LocalPostRow;

class LikeServiceTest {
    private static final long OWNER = 7L;
    private static final long USER = 8L;
    private static final long POST = 100L;

    private LikeDao likes;
    private LocalPostDao posts;
    private LikeService service;

    @BeforeEach
    void setUp() {
        likes = mock(LikeDao.class);
        posts = mock(LocalPostDao.class);
        service = new LikeService(likes, posts, new LikedPostReader(likes));
    }

    @Test
    void toggleAddsLikeAfterLockingPost() {
        givenPost(false);

        var result = service.toggle(USER, POST);

        assertThat(result.isLiked()).isTrue();
        assertThat(result.getLikeCount()).isEqualTo(4);
        var order = inOrder(posts, likes);
        order.verify(posts).findPostForUpdate(POST);
        order.verify(likes).existsLike(POST, USER);
        order.verify(likes).insertLike(POST, USER);
        order.verify(likes).changeLikeCount(POST, 1);
    }

    @Test
    void toggleCancelsExistingLike() {
        givenPost(false);
        when(likes.existsLike(POST, USER)).thenReturn(true);

        var result = service.toggle(USER, POST);

        assertThat(result.isLiked()).isFalse();
        assertThat(result.getLikeCount()).isEqualTo(2);
        verify(likes).deleteLike(POST, USER);
        verify(likes).changeLikeCount(POST, -1);
        verify(likes, never()).insertLike(anyLong(), anyLong());
    }

    @Test
    void hiddenPostIsOnlyLikableByItsAuthor() {
        givenPost(true);

        assertThatThrownBy(() -> service.toggle(USER, POST)).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
        verifyNoInteractions(likes);
        assertThat(service.toggle(OWNER, POST).isLiked()).isTrue();
    }

    @Test
    void cancelAllOnlyDecreasesPostsWhoseLikeWasReallyRemoved() {
        givenPost(false);
        when(posts.findPostForUpdate(101L)).thenReturn(Optional.of(new LocalPostRow()));
        when(likes.findLikedPostIds(USER)).thenReturn(List.of(99L, POST, 101L));
        when(likes.deleteLike(POST, USER)).thenReturn(1);

        service.cancelAll(USER);

        // 99번 글은 이미 지워졌고, 101번 글의 좋아요는 그사이 취소됐습니다.
        verify(likes).changeLikeCount(POST, -1);
        verify(likes, never()).changeLikeCount(eq(99L), anyInt());
        verify(likes, never()).changeLikeCount(eq(101L), anyInt());
    }

    private void givenPost(boolean hidden) {
        LocalPostRow row = new LocalPostRow();
        ReflectionTestUtils.setField(row, "postId", POST);
        ReflectionTestUtils.setField(row, "userId", OWNER);
        ReflectionTestUtils.setField(row, "likeCount", 3);
        ReflectionTestUtils.setField(row, "hidden", hidden);
        when(posts.findPostForUpdate(POST)).thenReturn(Optional.of(row));
    }
}
