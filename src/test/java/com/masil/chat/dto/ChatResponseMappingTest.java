package com.masil.chat.dto;

import static com.masil.chat.ChatFixtures.NOW;
import static com.masil.chat.ChatFixtures.messageRow;
import static com.masil.chat.ChatFixtures.roomRow;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.chat.domain.ChatMessageType;
import com.masil.chat.domain.ChatRoomType;

class ChatResponseMappingTest {
    @Test
    void directRoomShowsOtherUserLastMessageAndUnreadCount() {
        ChatRoomRow row = roomRow(5L, 1L, Map.of("otherUserId", 2L, "otherNickname", "상대",
                "lastMessageId", 9L, "lastMessageType", ChatMessageType.IMAGE, "lastSenderId", 2L,
                "lastSenderNickname", "상대", "lastMessageAt", NOW.plusMinutes(1), "unreadCount", 3L,
                "lastReadMessageId", 6L, "recruitId", 11L));
        ReflectionTestUtils.setField(row, "recruitTitle", "바다 투어");

        ChatRoomResponse room = ChatRoomResponse.from(row);

        assertThat(room.getRoomId()).isEqualTo("5");
        assertThat(room.getRoomType()).isEqualTo("DIRECT");
        assertThat(room.getRecruitId()).isEqualTo("11");
        assertThat(room.getRecruitTitle()).isEqualTo("바다 투어");
        assertThat(room.getTitle()).isNull();
        assertThat(room.getOtherUser().getUserId()).isEqualTo("2");
        assertThat(room.getOtherUser().getNickname()).isEqualTo("상대");
        assertThat(room.getLastMessage().getPreview()).isEqualTo("사진을 보냈습니다.");
        assertThat(room.getLastMessage().getSenderNickname()).isEqualTo("상대");
        assertThat(room.getLastMessageAt()).isEqualTo(NOW.plusMinutes(1));
        assertThat(room.getLastReadMessageId()).isEqualTo("6");
        assertThat(room.getUnreadCount()).isEqualTo(3);
    }

    @Test
    void withdrawnPartnerAndSenderAreShownAsWithdrawnUser() {
        ChatRoomRow row = roomRow(5L, 1L, Map.of("readOnly", true, "lastMessageId", 9L,
                "lastMessageType", ChatMessageType.TEXT, "lastContent", "안녕하세요", "lastMessageAt", NOW));

        ChatRoomResponse room = ChatRoomResponse.from(row);

        assertThat(room.isReadOnly()).isTrue();
        assertThat(room.getOtherUser().getUserId()).isNull();
        assertThat(room.getOtherUser().getNickname()).isEqualTo("탈퇴한 회원");
        assertThat(room.getLastMessage().getSenderId()).isNull();
        assertThat(room.getLastMessage().getSenderNickname()).isEqualTo("탈퇴한 회원");
        assertThat(room.getLastMessage().getPreview()).isEqualTo("안녕하세요");
    }

    @Test
    void groupRoomWithoutMessagesUsesCreationTimeAndHasNoOtherUser() {
        ChatRoomRow row = roomRow(5L, 1L, Map.of("roomType", ChatRoomType.GROUP, "title", "모임"));

        ChatRoomResponse room = ChatRoomResponse.from(row);

        assertThat(room.getOtherUser()).isNull();
        assertThat(room.getLastMessage()).isNull();
        assertThat(room.getLastMessageAt()).isEqualTo(NOW);
        assertThat(room.getTitle()).isEqualTo("모임");
    }

    @Test
    void messageMapping() {
        ChatMessageRow system = messageRow(3L, 5L, null, null, ChatMessageType.SYSTEM, "모집이 취소되었습니다");
        ChatMessageResponse systemResponse = ChatMessageResponse.from(system);
        assertThat(systemResponse.getSenderId()).isNull();
        assertThat(systemResponse.getSenderNickname()).isNull();
        assertThat(systemResponse.getFile()).isNull();

        ChatMessageRow withdrawn = messageRow(4L, 5L, null, null, ChatMessageType.FILE, null);
        ReflectionTestUtils.setField(withdrawn, "fileId", 77L);
        ReflectionTestUtils.setField(withdrawn, "fileOriginalName", "메모.txt");
        ReflectionTestUtils.setField(withdrawn, "fileContentType", "text/plain");
        ReflectionTestUtils.setField(withdrawn, "fileSize", 12L);
        ChatMessageResponse file = ChatMessageResponse.from(withdrawn);
        assertThat(file.getMessageId()).isEqualTo("4");
        assertThat(file.getRoomId()).isEqualTo("5");
        assertThat(file.getSenderNickname()).isEqualTo("탈퇴한 회원");
        assertThat(file.getFile().getFileId()).isEqualTo("77");
        assertThat(file.getFile().getOriginalName()).isEqualTo("메모.txt");
        assertThat(file.getFile().getFileSize()).isEqualTo(12L);
    }

    @Test
    void leaveMessageIsSentAsSystemMessage() {
        ChatMessageResponse leave = ChatMessageResponse.from(
                messageRow(6L, 5L, null, null, ChatMessageType.LEAVE, "여행자님이 나갔습니다."));
        assertThat(leave.getMessageType()).isEqualTo("SYSTEM");
        assertThat(leave.getContent()).isEqualTo("여행자님이 나갔습니다.");
        assertThat(leave.getSenderId()).isNull();
        assertThat(leave.getSenderNickname()).isNull();

        ChatRoomResponse room = ChatRoomResponse.from(roomRow(5L, 1L, Map.of("lastMessageId", 6L,
                "lastMessageType", ChatMessageType.LEAVE, "lastContent", "여행자님이 나갔습니다.",
                "lastMessageAt", NOW)));
        assertThat(room.getLastMessage().getMessageType()).isEqualTo("SYSTEM");
        assertThat(room.getLastMessage().getPreview()).isEqualTo("여행자님이 나갔습니다.");
        assertThat(room.getLastMessage().getSenderNickname()).isNull();
    }
}
