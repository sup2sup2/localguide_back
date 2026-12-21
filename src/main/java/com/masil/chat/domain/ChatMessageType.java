package com.masil.chat.domain;

/** 채팅 메시지 유형입니다. SYSTEM은 서버만 만들고 클라이언트는 보낼 수 없습니다. */
public enum ChatMessageType {
    TEXT,
    IMAGE,
    FILE,
    SYSTEM
}
