package com.masil.chat.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 커밋 뒤에 열린 WebSocket 세션의 방 수신 권한을 바꿉니다.
 * <ul>
 *   <li>GRANT: 방에 (다시) 들어온 회원이 이미 구독 중이면 그 방 메시지를 받게 합니다.</li>
 *   <li>REVOKE: 방을 나간 회원의 기존 구독으로 그 방 메시지가 더 가지 않게 합니다.</li>
 *   <li>CLOSE_USER: 탈퇴한 회원의 연결을 모두 끊습니다(roomId는 null).</li>
 * </ul>
 */
@Getter
@AllArgsConstructor
public class ChatAccessEvent {
    public enum Type {
        GRANT, REVOKE, CLOSE_USER
    }

    private final Type type;
    private final long userId;
    private final Long roomId;
}
