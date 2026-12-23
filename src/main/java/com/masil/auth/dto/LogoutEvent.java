package com.masil.auth.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 로그아웃했거나 토큰 재사용으로 폐기한 로그인 세션입니다. 커밋된 뒤에 그 세션의 채팅 연결을 끊습니다. */
@Getter
@AllArgsConstructor
public class LogoutEvent {
    private final String sessionId;
}
