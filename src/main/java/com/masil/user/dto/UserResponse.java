package com.masil.user.dto;

import com.masil.user.domain.User;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class UserResponse {
    private String userId;
    private String nickname;
    private String provider;

    public static UserResponse from(User user) {
        return new UserResponse(Long.toString(user.getUserId()), user.getNickname(), user.getProvider());
    }
}
