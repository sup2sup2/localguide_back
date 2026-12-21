package com.masil.chat.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 1:1 방의 상대 회원입니다. 상대가 탈퇴했으면 userId는 null, nickname은 "탈퇴한 회원"입니다. */
@Getter
@AllArgsConstructor
public class ChatUserResponse {
    private final String userId;
    private final String nickname;
}
