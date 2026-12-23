package com.masil.admin.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.masil.admin.dao.AdminDao;
import com.masil.admin.dto.AdminPageResponse;
import com.masil.admin.dto.AdminUserResponse;
import com.masil.admin.dto.AdminUserSearchCondition;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.user.dao.UserDao;
import com.masil.user.domain.User;
import com.masil.user.service.UserService;
import com.masil.verification.service.LocalVerificationService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/** 관리자 회원 관리(F901): 회원 목록·검색, 강제 탈퇴, 현지인 인증 강제 해제입니다. */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminUserService {
    static final String ADMIN_ROLE = "ADMIN";

    private final AdminDao admin;
    private final UserDao users;
    private final UserService userService;
    private final LocalVerificationService verifications;

    /** 가입 최신순입니다. */
    @Transactional(readOnly = true)
    public AdminPageResponse<AdminUserResponse> getUsers(AdminUserSearchCondition condition) {
        List<AdminUserResponse> content = admin.findUsers(condition).stream()
                .map(row -> AdminUserResponse.of(row, condition.getNow())).toList();
        return AdminPageResponse.of(content, condition.getPageRequest(), admin.countUsers(condition));
    }

    /**
     * 회원을 강제 탈퇴시킵니다. 일반 탈퇴({@link UserService#withdraw})를 그대로 불러 같은 정리 규칙
     * (모집 취소 알림·환불, 채팅 보존, 파일 정리, 좋아요 집계)을 적용합니다(docs/features/users.md "회원 탈퇴 정책" 7번).
     * 없는 회원은 404 NOT_FOUND, 관리자 본인이나 다른 관리자는 409 ADMIN_ACCOUNT_PROTECTED입니다.
     * <p>
     * 이 메서드는 트랜잭션을 열지 않습니다. 탈퇴의 쓰기는 모두 {@link UserService#withdraw}의 트랜잭션에서 일어나므로,
     * 본인 탈퇴와 같은 트랜잭션 범위·잠금 순서(추천 글 → 모집 글 → 채팅방 → 회원 행)를 그대로 씁니다. 회원 존재와 권한은
     * 잠그지 않는 읽기로 확인합니다. 회원 행을 여기서 먼저 잠그면 채팅 정리보다 회원 행을 먼저 잠그게 되어 교착할 수 있습니다.
     * 확인한 뒤 탈퇴 전에 회원이 사라지면 탈퇴가 401 UNAUTHORIZED를 던지므로 404 NOT_FOUND로 바꿉니다.
     */
    public void withdraw(long adminId, long userId) {
        User target = users.findById(userId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (userId == adminId || ADMIN_ROLE.equals(target.getRole())) {
            throw new BusinessException(ErrorCode.ADMIN_ACCOUNT_PROTECTED);
        }
        try {
            userService.withdraw(userId);
        } catch (BusinessException ex) {
            if (ex.getErrorCode() == ErrorCode.UNAUTHORIZED) {
                throw new BusinessException(ErrorCode.NOT_FOUND);
            }
            throw ex;
        }
        log.info("Admin withdrew user: adminId={}, userId={}", adminId, userId);
    }

    /** 회원의 현지인 인증을 지웁니다. 인증 기록이 없으면(없는 회원 포함) 404 NOT_FOUND입니다. */
    public void revokeVerification(long adminId, long userId) {
        verifications.revoke(userId);
        log.info("Admin revoked local verification: adminId={}, userId={}", adminId, userId);
    }
}
