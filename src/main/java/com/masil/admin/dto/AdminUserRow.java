package com.masil.admin.dto;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 회원 한 명과 그 회원의 현지인 인증(없으면 인증 칸이 모두 null)을 함께 읽은 결과입니다. */
@Getter
@NoArgsConstructor
public class AdminUserRow {
    private long userId;
    private String nickname;
    private String provider;
    private String role;
    private LocalDateTime createdAt;
    private String regionCode;
    private String regionName;
    private LocalDateTime verifiedAt;
    private LocalDateTime expiresAt;
}
