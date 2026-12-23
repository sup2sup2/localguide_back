package com.masil.chat.service;

import java.util.Locale;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.masil.chat.dao.ChatRoomDao;
import com.masil.chat.domain.ChatMessageType;
import com.masil.chat.domain.ChatRoom;
import com.masil.chat.domain.ChatRoomType;
import com.masil.chat.dto.ChatMessageSendRequest;
import com.masil.chat.dto.ChatMessageWrite;
import com.masil.file.domain.FileDomainType;
import com.masil.file.domain.StoredFile;
import com.masil.file.service.FileService;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.global.text.VisibleText;

import lombok.RequiredArgsConstructor;

/** STOMP {@code SEND /pub/chat/messages}로 받은 메시지를 저장합니다(F701). */
@Service
@RequiredArgsConstructor
public class ChatMessageService {
    /** 메시지 내용 최대 길이(chat_messages.content VARCHAR(1000))입니다. DB처럼 이모지도 한 글자로 셉니다. */
    static final int MAX_CONTENT_LENGTH = 1000;

    private final ChatRoomDao rooms;
    private final FileService files;
    private final ChatRoomSupport support;

    /**
     * 메시지를 저장하고, 커밋되면 {@code /sub/chat/rooms/{roomId}}와 참여자별
     * {@code /sub/users/{userId}/chat-updates}로 보냅니다. 검사 순서와 오류:
     * <ol>
     *   <li>요청 형식: roomId 없음, messageType이 TEXT·IMAGE·FILE이 아님(SYSTEM 포함), TEXT 내용이 비었거나 1000자 초과,
     *       IMAGE·FILE에 fileId가 없거나 content가 있음, TEXT에 fileId가 있음 → 400 INVALID_REQUEST</li>
     *   <li>방이 없거나 참여자가 아님 → 404 NOT_FOUND</li>
     *   <li>읽기 전용 방 → 409 CHAT_ROOM_READ_ONLY</li>
     *   <li>1:1 방의 상대가 방을 나감 → 409 CHAT_PARTNER_LEFT (상대가 다시 참여하면 보낼 수 있음)</li>
     *   <li>첨부: 내가 올린 CHAT 파일이 아니거나 삭제 대기·없음 → 404 FILE_NOT_FOUND,
     *       IMAGE인데 이미지 파일이 아님 → 400 UNSUPPORTED_FILE_TYPE</li>
     * </ol>
     *
     * READ COMMITTED로 실행합니다. 방이나 첨부 잠금을 기다리는 동안 커밋된 읽음 위치도 참여자별 미읽음 수에 반영합니다.
     *
     * @return 저장한 메시지 ID
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public long send(long senderId, ChatMessageSendRequest request) {
        ChatMessageType type = validate(request);
        long roomId = request.getRoomId();
        // 배타 잠금: 저장하는 동안 방이 지워지거나(나가기) 읽기 전용으로 바뀌지(탈퇴) 않게 하고, 방의 마지막 메시지 ID를
        // 갱신합니다. 같은 방의 메시지 저장·참여자 추가·나가기는 이 잠금으로 줄을 섭니다(방 → 참여자 → 파일 순서로 잠금).
        ChatRoom room = rooms.findByIdForUpdate(roomId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        support.requireParticipant(roomId, senderId);
        if (room.isReadOnly()) {
            throw new BusinessException(ErrorCode.CHAT_ROOM_READ_ONLY);
        }
        if (room.getRoomType() == ChatRoomType.DIRECT && !support.hasOtherDirectParticipant(room, senderId)) {
            throw new BusinessException(ErrorCode.CHAT_PARTNER_LEFT);
        }
        Long fileId = null;
        if (type != ChatMessageType.TEXT) {
            StoredFile file = files.requireUsable(request.getFileId(), senderId, FileDomainType.CHAT);
            if (type == ChatMessageType.IMAGE
                    && !file.getContentType().toLowerCase(Locale.ROOT).startsWith("image/")) {
                throw new BusinessException(ErrorCode.UNSUPPORTED_FILE_TYPE);
            }
            fileId = file.getFileId();
        }
        return support.saveMessage(ChatMessageWrite.builder().roomId(roomId).senderId(senderId).messageType(type)
                .content(type == ChatMessageType.TEXT ? request.getContent() : null).fileId(fileId).build());
    }

    private static ChatMessageType validate(ChatMessageSendRequest request) {
        if (request == null || request.getRoomId() == null || request.getMessageType() == null) {
            throw invalid();
        }
        ChatMessageType type;
        try {
            type = ChatMessageType.valueOf(request.getMessageType());
        } catch (IllegalArgumentException ex) {
            throw invalid();
        }
        String content = request.getContent();
        boolean hasContent = !VisibleText.isBlank(content);
        switch (type) {
            case TEXT -> {
                if (!hasContent || content.codePointCount(0, content.length()) > MAX_CONTENT_LENGTH
                        || request.getFileId() != null) {
                    throw invalid();
                }
            }
            case IMAGE, FILE -> {
                if (request.getFileId() == null || hasContent) {
                    throw invalid();
                }
            }
            default -> throw invalid();
        }
        return type;
    }

    private static BusinessException invalid() {
        return new BusinessException(ErrorCode.INVALID_REQUEST);
    }
}
