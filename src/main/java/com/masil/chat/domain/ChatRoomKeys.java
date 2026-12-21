package com.masil.chat.domain;

/**
 * chat_rooms.room_key 형식입니다. UNIQUE 제약으로 같은 방이 두 번 만들어지지 않게 합니다.
 * <ul>
 *   <li>DIRECT: {@code direct:{작은 회원 ID}:{큰 회원 ID}:{recruitId, 없으면 0}}</li>
 *   <li>GROUP: {@code group:{recruitId}}</li>
 * </ul>
 */
public final class ChatRoomKeys {
    private ChatRoomKeys() {
    }

    public static String direct(long userA, long userB, Long recruitId) {
        return "direct:%d:%d:%d".formatted(Math.min(userA, userB), Math.max(userA, userB),
                recruitId == null ? 0L : recruitId);
    }

    public static String group(long recruitId) {
        return "group:" + recruitId;
    }
}
