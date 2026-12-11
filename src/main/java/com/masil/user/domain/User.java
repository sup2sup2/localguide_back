package com.masil.user.domain;

import java.time.LocalDateTime;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class User {
    private Long userId;
    private String provider;
    private String providerUserId;
    private String nickname;
    private String role;
    private LocalDateTime termsAgreedAt;
    private LocalDateTime privacyAgreedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
