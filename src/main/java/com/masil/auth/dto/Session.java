package com.masil.auth.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class Session {
    private String userId;
    private String accessToken;
    private String refreshToken;
}
