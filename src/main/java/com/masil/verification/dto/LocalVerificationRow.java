package com.masil.verification.dto;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 회원의 인증 행과 지역 이름을 함께 읽은 결과입니다. */
@Getter
@NoArgsConstructor
public class LocalVerificationRow {
    private String regionCode;
    private String sidoName;
    private String sigunguName;
    private LocalDateTime verifiedAt;
    private LocalDateTime expiresAt;
}
