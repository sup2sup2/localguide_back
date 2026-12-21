package com.masil.verification.domain;

import java.time.LocalDateTime;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** local_verifications 한 행입니다. GPS 좌표는 두지 않습니다. */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class LocalVerification {
    private Long verificationId;
    private Long userId;
    private String regionCode;
    private LocalDateTime verifiedAt;
    private LocalDateTime expiresAt;

    /** 만료 시각이 되면(같은 시각 포함) 만료입니다. */
    public boolean isExpiredAt(LocalDateTime now) {
        return !now.isBefore(expiresAt);
    }
}
