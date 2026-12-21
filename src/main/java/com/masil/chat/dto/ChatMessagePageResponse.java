package com.masil.chat.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 메시지 이력 한 페이지입니다. messages는 최신 메시지부터이고, 다음 페이지는 nextCursor를 cursor로 보내 받습니다.
 * 더 없으면 hasNext=false, nextCursor=null입니다.
 */
@Getter
@AllArgsConstructor
public class ChatMessagePageResponse {
    private final List<ChatMessageResponse> messages;
    private final String nextCursor;
    private final boolean hasNext;
}
