package com.masil.chat.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 1:1 문의방 생성·조회 요청입니다. ID는 숫자나 숫자 문자열로 받습니다.
 * recruitId는 가이드 모집 글(F601)이 생기기 전이라 존재 여부를 확인하지 않고 저장만 합니다.
 */
@Getter
@NoArgsConstructor
public class ChatDirectRoomRequest {
    private Long targetUserId;
    private Long recruitId;
}
