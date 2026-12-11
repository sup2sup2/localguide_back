package com.masil.user.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class WithdrawalPreviewResponse {
    private String userId;
    private long localPosts;
    private long refreshTokens;

    public static WithdrawalPreviewResponse of(long userId, WithdrawalCounts counts) {
        return new WithdrawalPreviewResponse(Long.toString(userId), counts.getLocalPosts(), counts.getRefreshTokens());
    }
}
