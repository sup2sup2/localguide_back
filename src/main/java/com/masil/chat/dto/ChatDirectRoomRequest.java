package com.masil.chat.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 1:1 문의방 생성·조회 요청입니다. ID는 숫자나 숫자 문자열로 받습니다.
 * recruitId는 선택이고, 주면 가이드 모집 글(F601)이 있어야 합니다(없으면 404 NOT_FOUND, 숨김·취소된 글은 허용).
 */
@Getter
@NoArgsConstructor
public class ChatDirectRoomRequest {
    private Long targetUserId;
    private Long recruitId;
}
