package com.masil.chat.domain;

/** 화면에 보일 채팅 문구 규칙입니다. */
public final class ChatDisplay {
    /** 보낸 회원이나 1:1 상대가 탈퇴했을 때 보이는 이름입니다(docs/features/users.md "회원 탈퇴 정책" 4번). */
    public static final String WITHDRAWN_USER = "탈퇴한 회원";
    static final String IMAGE_PREVIEW = "사진을 보냈습니다.";
    static final String FILE_PREVIEW = "파일을 보냈습니다.";

    private ChatDisplay() {
    }

    /** 채팅 목록의 마지막 메시지 미리보기입니다. IMAGE·FILE은 안내 문구를 보여 줍니다. */
    public static String preview(ChatMessageType type, String content) {
        if (type == null) {
            return null;
        }
        return switch (type) {
            case IMAGE -> IMAGE_PREVIEW;
            case FILE -> FILE_PREVIEW;
            case TEXT, SYSTEM, LEAVE -> content;
        };
    }

    /** API·실시간 응답의 messageType입니다. LEAVE는 화면에서 시스템 메시지와 같으므로 SYSTEM으로 내보냅니다. */
    public static String messageType(ChatMessageType type) {
        return (type == ChatMessageType.LEAVE ? ChatMessageType.SYSTEM : type).name();
    }

    /** 보낸 회원 이름입니다. SYSTEM·LEAVE는 null, 보낸 회원이 탈퇴했으면(senderId가 null) "탈퇴한 회원"입니다. */
    public static String senderNickname(ChatMessageType type, Long senderId, String nickname) {
        if (type == ChatMessageType.SYSTEM || type == ChatMessageType.LEAVE) {
            return null;
        }
        return senderId == null || nickname == null ? WITHDRAWN_USER : nickname;
    }

    /** 채팅방(1:1·GROUP)을 나갔을 때 남은 참여자에게 보이는 LEAVE 메시지입니다. */
    public static String leftMessage(String nickname) {
        return (nickname == null ? WITHDRAWN_USER : nickname) + "님이 나갔습니다.";
    }

    /** GROUP 방 참여자가 회원 탈퇴했을 때 남은 참여자에게 보이는 시스템 메시지입니다. */
    public static String withdrewMessage(String nickname) {
        return (nickname == null ? WITHDRAWN_USER : nickname) + "님이 탈퇴했습니다.";
    }
}
