package com.masil.chat.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import tools.jackson.databind.json.JsonMapper;

class ChatStompErrorHandlerTest {
    private final ChatStompErrorHandler handler = new ChatStompErrorHandler(JsonMapper.builder().build());

    @Test
    void errorFrameCarriesErrorCodeAndCommonResponseBody() {
        StompHeaderAccessor client = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        client.setReceipt("r-1");
        Message<byte[]> clientMessage = MessageBuilder.createMessage(new byte[0], client.getMessageHeaders());

        Message<byte[]> error = handler.handleClientMessageProcessingError(clientMessage,
                new MessageDeliveryException(clientMessage, new BusinessException(ErrorCode.NOT_FOUND)));

        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(error);
        assertThat(accessor.getCommand()).isEqualTo(StompCommand.ERROR);
        assertThat(accessor.getMessage()).isEqualTo("NOT_FOUND");
        assertThat(accessor.getReceiptId()).isEqualTo("r-1");
        assertThat(new String(error.getPayload(), StandardCharsets.UTF_8))
                .contains("\"success\":false").contains("\"code\":\"NOT_FOUND\"");
    }

    @Test
    void unknownFailuresAreInvalidRequest() {
        assertThat(ChatStompErrorHandler.errorCode(new IllegalStateException("bad frame")))
                .isEqualTo(ErrorCode.INVALID_REQUEST);
        assertThat(ChatStompErrorHandler.errorCode(new RuntimeException(new BusinessException(ErrorCode.UNAUTHORIZED))))
                .isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    void destinations() {
        assertThat(ChatDestinations.roomId("/sub/chat/rooms/12")).isEqualTo(12L);
        assertThat(ChatDestinations.roomId("/sub/chat/rooms/12/x")).isNull();
        assertThat(ChatDestinations.roomId("/sub/chat/rooms/abc")).isNull();
        assertThat(ChatDestinations.updatesUserId("/sub/users/3/chat-updates")).isEqualTo(3L);
        assertThat(ChatDestinations.updatesUserId(null)).isNull();
        assertThat(ChatDestinations.userUpdates(3L)).isEqualTo("/sub/users/3/chat-updates");
    }
}
