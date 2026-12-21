package com.masil.chat.support;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 채팅 STOMP 목적지입니다(docs/features/chat-files.md "WebSocket (STOMP)"). */
public final class ChatDestinations {
    /** 메시지 보내기(PUBLISH)입니다. 클라이언트가 SEND할 수 있는 유일한 목적지입니다. */
    public static final String SEND = "/pub/chat/messages";
    /** SEND 처리 오류를 보낸 세션에만 돌려주는 목적지입니다. 클라이언트는 이 주소를 그대로 구독합니다. */
    public static final String ERRORS = "/user/queue/errors";

    private static final String ROOM_PREFIX = "/sub/chat/rooms/";
    private static final Pattern ROOM = Pattern.compile("/sub/chat/rooms/(\\d{1,18})");
    private static final Pattern USER_UPDATES = Pattern.compile("/sub/users/(-?\\d{1,18})/chat-updates");

    private ChatDestinations() {
    }

    public static String room(long roomId) {
        return ROOM_PREFIX + roomId;
    }

    public static String userUpdates(long userId) {
        return "/sub/users/" + userId + "/chat-updates";
    }

    /** 방 구독 목적지면 방 ID, 아니면 null입니다. */
    public static Long roomId(String destination) {
        return match(ROOM, destination);
    }

    /** 채팅 목록 갱신 구독 목적지면 회원 ID, 아니면 null입니다. */
    public static Long updatesUserId(String destination) {
        return match(USER_UPDATES, destination);
    }

    private static Long match(Pattern pattern, String destination) {
        if (destination == null) {
            return null;
        }
        Matcher matcher = pattern.matcher(destination);
        return matcher.matches() ? Long.parseLong(matcher.group(1)) : null;
    }
}
