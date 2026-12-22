package com.masil.chat.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** AI가 답한 요약입니다. 사람 이름은 닉네임이 아니라 "참여자1" 같은 별칭입니다. */
@Getter
@AllArgsConstructor
public class ChatSummaryText {
    private final String summary;
    private final List<String> decisions;
    private final List<String> openQuestions;
}
