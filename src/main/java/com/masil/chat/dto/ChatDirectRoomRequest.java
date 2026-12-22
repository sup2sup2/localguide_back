package com.masil.chat.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 1:1 문의방 생성·조회 요청입니다. ID는 숫자나 숫자 문자열로 받습니다.
 * 둘 다 필수입니다. recruitId는 있는 가이드 모집 글(F601)이어야 하고(없으면 404 NOT_FOUND, 숨김·취소된 글은 허용),
 * targetUserId는 그 글의 작성자여야 합니다(아니면 403 FORBIDDEN).
 */
@Getter
@NoArgsConstructor
public class ChatDirectRoomRequest {
    private Long targetUserId;
    private Long recruitId;
}
