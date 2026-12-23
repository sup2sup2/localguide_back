package com.masil.chat.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** AI가 답한 요약입니다. 사람 이름은 닉네임이 아니라 "참여자1" 같은 별칭입니다. 이 모양의 JSON으로 답을 받습니다. */
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class ChatSummaryText {
    private String summary;
    private List<String> decisions;
    private List<String> openQuestions;
}
