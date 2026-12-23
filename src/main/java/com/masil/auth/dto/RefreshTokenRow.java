package com.masil.auth.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 한 로그인 세션의 Refresh Token 행입니다. 토큰 원문은 없고 해시만 있습니다. */
@Getter
@NoArgsConstructor
public class RefreshTokenRow {
    private long tokenId;
    private String tokenHash;
    /** 이미 새 토큰으로 바꿨는지입니다. */
    private boolean rotated;
    /** 만료되지 않았고, 바꿨다면 유예 안인지입니다. */
    private boolean usable;
}
