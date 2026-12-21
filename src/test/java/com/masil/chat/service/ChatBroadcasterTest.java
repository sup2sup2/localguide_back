package com.masil.chat.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.SimpMessageSendingOperations;

import com.masil.chat.dto.ChatAccessEvent;
import com.masil.chat.dto.ChatBroadcastEvent;
import com.masil.chat.dto.ChatMessageResponse;
import com.masil.chat.dto.ChatRoomResponse;
import com.masil.chat.support.ChatSessionRegistry;

class ChatBroadcasterTest {
    private final SimpMessageSendingOperations messaging = mock(SimpMessageSendingOperations.class);
    private final ChatSessionRegistry sessions = mock(ChatSessionRegistry.class);
    private final ChatBroadcaster broadcaster = new ChatBroadcaster(messaging, sessions);

    @Test
    void sendsMessageToRoomAndSummariesToEachUser() {
        ChatMessageResponse message = mock(ChatMessageResponse.class);
        ChatRoomResponse first = mock(ChatRoomResponse.class);
        ChatRoomResponse second = mock(ChatRoomResponse.class);
        Map<Long, ChatRoomResponse> updates = new LinkedHashMap<>();
        updates.put(1L, first);
        updates.put(2L, second);

        broadcaster.broadcast(new ChatBroadcastEvent(5L, message, updates));

        verify(messaging).convertAndSend("/sub/chat/rooms/5", message);
        verify(messaging).convertAndSend("/sub/users/1/chat-updates", first);
        verify(messaging).convertAndSend("/sub/users/2/chat-updates", second);
    }

    @Test
    void sendFailureDoesNotEscapeAfterCommit() {
        doThrow(new MessagingException("closed")).when(messaging).convertAndSend(anyString(), any(Object.class));

        broadcaster.broadcast(new ChatBroadcastEvent(5L, mock(ChatMessageResponse.class), Map.of()));
    }

    @Test
    void accessEventsChangeSessions() {
        broadcaster.changeAccess(new ChatAccessEvent(ChatAccessEvent.Type.GRANT, 1L, 5L));
        broadcaster.changeAccess(new ChatAccessEvent(ChatAccessEvent.Type.REVOKE, 1L, 5L));
        broadcaster.changeAccess(new ChatAccessEvent(ChatAccessEvent.Type.CLOSE_USER, 1L, null));

        verify(sessions).grant(1L, 5L);
        verify(sessions).revoke(1L, 5L);
        verify(sessions).closeUser(1L);
    }
}
