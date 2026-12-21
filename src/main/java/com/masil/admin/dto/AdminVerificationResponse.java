package com.masil.admin.dto;

import java.time.LocalDateTime;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 회원 목록에 보이는 현지인 인증입니다. status는 VERIFIED(만료 전) 또는 EXPIRED입니다. */
@Getter
@AllArgsConstructor
public class AdminVerificationResponse {
    private final String regionCode;
    private final String regionName;
    private final LocalDateTime verifiedAt;
    private final LocalDateTime expiresAt;
    private final String status;
}
