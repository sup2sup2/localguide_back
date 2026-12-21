package com.masil.admin.dto;

import java.time.LocalDateTime;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 관리자 회원 목록의 한 줄입니다. verificationStatus는 NONE·VERIFIED·EXPIRED이고,
 * 인증 기록이 없으면(NONE) verification은 null입니다.
 */
@Getter
@AllArgsConstructor
public class AdminUserResponse {
    private final String userId;
    private final String nickname;
    private final String provider;
    private final String role;
    private final LocalDateTime createdAt;
    private final String verificationStatus;
    private final AdminVerificationResponse verification;

    /** 만료 시각이 now와 같거나 지났으면 EXPIRED입니다(LocalVerificationResponse와 같은 기준). */
    public static AdminUserResponse of(AdminUserRow row, LocalDateTime now) {
        AdminVerificationResponse verification = null;
        String status = AdminUserSearchCondition.NONE;
        if (row.getExpiresAt() != null) {
            status = now.isBefore(row.getExpiresAt()) ? AdminUserSearchCondition.VERIFIED
                    : AdminUserSearchCondition.EXPIRED;
            verification = new AdminVerificationResponse(row.getRegionCode(), row.getRegionName(),
                    row.getVerifiedAt(), row.getExpiresAt(), status);
        }
        return new AdminUserResponse(Long.toString(row.getUserId()), row.getNickname(), row.getProvider(),
                row.getRole(), row.getCreatedAt(), status, verification);
    }
}
