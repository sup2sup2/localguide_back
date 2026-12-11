package com.masil.user.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class WithdrawalCounts {
    private long localPosts;
    private long refreshTokens;
}
