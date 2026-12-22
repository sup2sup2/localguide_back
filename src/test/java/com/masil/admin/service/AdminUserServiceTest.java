package com.masil.admin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import com.masil.admin.dao.AdminDao;
import com.masil.admin.dto.AdminPageResponse;
import com.masil.admin.dto.AdminUserResponse;
import com.masil.admin.dto.AdminUserRow;
import com.masil.admin.dto.AdminUserSearchCondition;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.user.dao.UserDao;
import com.masil.user.domain.User;
import com.masil.user.service.UserService;
import com.masil.verification.service.LocalVerificationService;

class AdminUserServiceTest {
    private static final long ADMIN = 1L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 22, 10, 0);

    private AdminDao admin;
    private UserDao users;
    private UserService userService;
    private LocalVerificationService verifications;
    private AdminUserService service;

    @BeforeEach
    void setUp() {
        admin = mock(AdminDao.class);
        users = mock(UserDao.class);
        userService = mock(UserService.class);
        verifications = mock(LocalVerificationService.class);
        service = new AdminUserService(admin, users, userService, verifications);
    }

    @Test
    void withdrawUsesNormalWithdrawalWithoutLockingFirst() throws Exception {
        when(users.findById(7L)).thenReturn(Optional.of(user(7L, "USER")));
        service.withdraw(ADMIN, 7L);
        verify(userService).withdraw(7L);
        verify(users, never()).findByIdForUpdate(anyLong());
        // 탈퇴의 쓰기는 UserService.withdraw의 트랜잭션에서만 일어나도록, 여기서는 트랜잭션을 열지 않습니다.
        assertThat(AdminUserService.class.getMethod("withdraw", long.class, long.class)
                .isAnnotationPresent(Transactional.class)).isFalse();
        assertThat(AdminUserService.class.isAnnotationPresent(Transactional.class)).isFalse();
    }

    @Test
    void adminAccountsAndMissingUsersAreRejected() {
        when(users.findById(ADMIN)).thenReturn(Optional.of(user(ADMIN, "ADMIN")));
        when(users.findById(2L)).thenReturn(Optional.of(user(2L, "ADMIN")));
        when(users.findById(9L)).thenReturn(Optional.empty());

        assertError(() -> service.withdraw(ADMIN, ADMIN), ErrorCode.ADMIN_ACCOUNT_PROTECTED);
        assertError(() -> service.withdraw(ADMIN, 2L), ErrorCode.ADMIN_ACCOUNT_PROTECTED);
        assertError(() -> service.withdraw(ADMIN, 9L), ErrorCode.NOT_FOUND);
        verify(userService, never()).withdraw(anyLong());
    }

    @Test
    void userRemovedBeforeWithdrawalIsNotFound() {
        when(users.findById(7L)).thenReturn(Optional.of(user(7L, "USER")));
        doThrow(new BusinessException(ErrorCode.UNAUTHORIZED)).when(userService).withdraw(7L);
        assertError(() -> service.withdraw(ADMIN, 7L), ErrorCode.NOT_FOUND);

        doThrow(new BusinessException(ErrorCode.INVALID_REQUEST)).when(userService).withdraw(7L);
        assertError(() -> service.withdraw(ADMIN, 7L), ErrorCode.INVALID_REQUEST);
    }

    @Test
    void revokeDelegatesToVerification() {
        service.revokeVerification(ADMIN, 7L);
        verify(verifications).revoke(7L);

        doThrow(new BusinessException(ErrorCode.NOT_FOUND)).when(verifications).revoke(8L);
        assertError(() -> service.revokeVerification(ADMIN, 8L), ErrorCode.NOT_FOUND);
    }

    @Test
    void usersPageCarriesVerificationStatus() {
        var condition = AdminUserSearchCondition.of(null, null, 2, 2, NOW);
        when(admin.findUsers(condition)).thenReturn(List.of(
                row(5L, null), row(4L, NOW.plusSeconds(1)), row(3L, NOW)));
        when(admin.countUsers(condition)).thenReturn(5L);

        AdminPageResponse<AdminUserResponse> page = service.getUsers(condition);

        assertThat(page.getPage()).isEqualTo(2);
        assertThat(page.getSize()).isEqualTo(2);
        assertThat(page.getTotalElements()).isEqualTo(5);
        assertThat(page.getTotalPages()).isEqualTo(3);
        assertThat(page.getContent()).extracting(AdminUserResponse::getUserId).containsExactly("5", "4", "3");
        assertThat(page.getContent()).extracting(AdminUserResponse::getVerificationStatus)
                .containsExactly("NONE", "VERIFIED", "EXPIRED");
        assertThat(page.getContent().get(0).getVerification()).isNull();
        assertThat(page.getContent().get(1).getVerification().getRegionName()).isEqualTo("서울특별시 종로구");
        assertThat(page.getContent().get(2).getVerification().getStatus()).isEqualTo("EXPIRED");
    }

    private static User user(long userId, String role) {
        return new User(userId, "KAKAO", "kakao-" + userId, "회원" + userId, role, null, null, null, null);
    }

    private static AdminUserRow row(long userId, LocalDateTime expiresAt) {
        AdminUserRow row = new AdminUserRow();
        ReflectionTestUtils.setField(row, "userId", userId);
        ReflectionTestUtils.setField(row, "nickname", "회원" + userId);
        ReflectionTestUtils.setField(row, "provider", "KAKAO");
        ReflectionTestUtils.setField(row, "role", "USER");
        if (expiresAt != null) {
            ReflectionTestUtils.setField(row, "regionCode", "11110");
            ReflectionTestUtils.setField(row, "regionName", "서울특별시 종로구");
            ReflectionTestUtils.setField(row, "verifiedAt", expiresAt.minusDays(90));
            ReflectionTestUtils.setField(row, "expiresAt", expiresAt);
        }
        return row;
    }

    private static void assertError(ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(code));
    }
}
