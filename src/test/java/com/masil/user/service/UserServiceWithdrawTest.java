package com.masil.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionOperations;

import com.masil.chat.service.ChatWithdrawalService;
import com.masil.file.domain.FileDomainType;
import com.masil.file.service.FileService;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.guide.service.GuideRecruitService;
import com.masil.localpost.service.LikeService;
import com.masil.user.dao.UserDao;
import com.masil.user.domain.User;

class UserServiceWithdrawTest {
    private static final long USER_ID = 7L;

    private UserDao dao;
    private FileService files;
    private LikeService likes;
    private ChatWithdrawalService chats;
    private GuideRecruitService recruits;
    private UserService service;

    @BeforeEach
    void setUp() {
        dao = mock(UserDao.class);
        files = mock(FileService.class);
        likes = mock(LikeService.class);
        chats = mock(ChatWithdrawalService.class);
        recruits = mock(GuideRecruitService.class);
        service = new UserService(dao, files, likes, chats, recruits,
                TransactionOperations.withoutTransaction());
    }

    @Test
    void cleansUpChatThenLocksUserThenFilesAndLikesBeforeDeleting() {
        when(likes.findPostIdsToLock(USER_ID)).thenReturn(List.of(3L, 5L));
        when(dao.findByIdForUpdate(USER_ID)).thenReturn(Optional.of(
                new User(USER_ID, "KAKAO", "kakao-7", "탈퇴회원", "USER", null, null, null, null)));

        service.withdraw(USER_ID);

        // 회원 행을 지우면 파일의 uploader_id는 NULL이 되고 좋아요는 함께 지워져 찾을 수 없으므로 순서가 중요합니다.
        var order = inOrder(dao, files, likes, chats, recruits);
        // 글은 다른 잠금을 쥐기 전에 먼저 잠급니다.
        order.verify(likes).lockPosts(List.of(3L, 5L));
        // 모집 취소 알림은 채팅방을 잠그므로 채팅 정리보다 먼저 합니다.
        order.verify(recruits).notifyWithdrawal(USER_ID);
        // 채팅 정리를 회원 행 잠금보다 먼저 불러야 상대가 1:1 방을 여는 요청과 교착하지 않습니다.
        order.verify(chats).handleWithdrawal(USER_ID);
        order.verify(dao).findByIdForUpdate(USER_ID);
        order.verify(files).markForDeletionByUploader(USER_ID, FileDomainType.LOCAL_POST);
        order.verify(files).markForDeletionByUploader(USER_ID, FileDomainType.GUIDE_RECRUIT);
        order.verify(likes).cancelAll(USER_ID);
        order.verify(dao).deleteById(USER_ID);
        verifyNoMoreInteractions(files);
    }

    @Test
    void missingUserIsUnauthorizedAndTouchesNothing() {
        when(dao.findByIdForUpdate(USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.withdraw(USER_ID)).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.UNAUTHORIZED));
        verifyNoInteractions(files);
        verify(likes, never()).cancelAll(USER_ID);
        verify(dao, never()).deleteById(USER_ID);
    }
}
