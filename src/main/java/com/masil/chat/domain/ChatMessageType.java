package com.masil.chat.domain;

/**
 * 채팅 메시지 유형입니다. SYSTEM·LEAVE는 서버만 만들고 클라이언트는 보낼 수 없습니다.
 * LEAVE는 "{닉네임}님이 나갔습니다." 안내로, 미읽음 수와 채팅 목록의 마지막 메시지에 넣지 않습니다.
 * API·실시간 응답에는 SYSTEM으로 내보냅니다({@link ChatDisplay#messageType}).
 */
public enum ChatMessageType {
    TEXT,
    IMAGE,
    FILE,
    SYSTEM,
    LEAVE
}
