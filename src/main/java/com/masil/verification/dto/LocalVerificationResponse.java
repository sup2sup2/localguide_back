package com.masil.verification.dto;

import java.time.LocalDateTime;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 현지인 인증 상태입니다. verified는 인증 기록이 있고 만료 전일 때만 true입니다.
 * 인증 기록이 없으면 verified=false이고 나머지 값은 모두 null입니다.
 */
@Getter
@AllArgsConstructor
public class LocalVerificationResponse {
    private final boolean verified;
    private final String regionCode;
    private final String sidoName;
    private final String sigunguName;
    private final LocalDateTime verifiedAt;
    private final LocalDateTime expiresAt;
    private final Boolean expired;

    public static LocalVerificationResponse none() {
        return new LocalVerificationResponse(false, null, null, null, null, null, null);
    }

    public static LocalVerificationResponse of(LocalVerificationRow row, LocalDateTime now) {
        boolean expired = !now.isBefore(row.getExpiresAt());
        return new LocalVerificationResponse(!expired, row.getRegionCode(), row.getSidoName(), row.getSigunguName(),
                row.getVerifiedAt(), row.getExpiresAt(), expired);
    }
}
