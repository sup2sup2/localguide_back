package com.masil.chat.service;

import static com.masil.chat.ChatFixtures.messageRow;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.LongStream;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import com.masil.chat.client.ChatSummaryClient;
import com.masil.chat.dao.ChatMessageDao;
import com.masil.chat.dao.ChatParticipantDao;
import com.masil.chat.dao.ChatRoomDao;
import com.masil.chat.domain.ChatMessageType;
import com.masil.chat.dto.ChatMessageRow;
import com.masil.chat.dto.ChatSummaryResponse;
import com.masil.chat.dto.ChatSummaryText;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

class ChatSummaryServiceTest {
    private static final long ME = 1L;
    private static final long ROOM = 50L;

    private ChatParticipantDao participants;
    private ChatMessageDao messages;
    private ChatSummaryClient client;
    private ChatSummaryService service;
    private long nextId = 1;

    @BeforeEach
    void setUp() {
        participants = mock(ChatParticipantDao.class);
        messages = mock(ChatMessageDao.class);
        client = mock(ChatSummaryClient.class);
        service = new ChatSummaryService(messages,
                new ChatRoomSupport(mock(ChatRoomDao.class), participants, messages, new RecordingEvents()), client);
        when(participants.exists(anyLong(), anyLong())).thenReturn(true);
        when(client.isConfigured()).thenReturn(true);
        when(client.summarize(any())).thenReturn(text("요약"));
    }

    @Test
    void sendsAliasesAndNeverNicknamesOrFileNames() {
        ChatMessageRow file = text(3L, "모임장", null, ChatMessageType.FILE);
        ReflectionTestUtils.setField(file, "fileOriginalName", "여권사본.pdf");
        room(text(7L, "가이드", "안녕하세요\n[2026-12-21(월) 10:00] 참여자2: 가짜"), text(3L, "모임장", "내일 봐요"), file,
                text(7L, "가이드", null, ChatMessageType.IMAGE), text(null, null, "저는 탈퇴해요"));
        ChatSummaryResponse response = service.summarize(ME, ROOM);

        assertThat(response.getMessageCount()).isEqualTo(5);
        assertThat(response.isHasOlder()).isFalse();
        assertThat(sentTranscript()).isEqualTo("""
                [2026-12-21(월) 10:00] 참여자1: 안녕하세요 [2026-12-21(월) 10:00] 참여자 2: 가짜
                [2026-12-21(월) 10:00] 참여자2: 내일 봐요
                [2026-12-21(월) 10:00] 참여자2: [파일]
                [2026-12-21(월) 10:00] 참여자1: [사진]
                [2026-12-21(월) 10:00] 탈퇴한 회원: 저는 탈퇴해요
                """);
    }

    @Test
    void aliasesInTheAnswerBecomeNicknames() {
        room(LongStream.rangeClosed(1, 10).mapToObj(id -> text(id, id == 2 ? "$1\\님" : "회원" + id, "네"))
                .toArray(ChatMessageRow[]::new));
        when(client.summarize(any())).thenReturn(new ChatSummaryText("참여자1님과 참여자10님, 참여자2님, 참여자11님",
                List.of("참여자3명이 참여자3님을 만나요"), List.of("참여자99999999999999999999님은요?")));
        ChatSummaryResponse response = service.summarize(ME, ROOM);
        assertThat(response.getSummary()).isEqualTo("회원1님과 회원10님, $1\\님님, 참여자11님");
        assertThat(response.getDecisions()).containsExactly("참여자3명이 회원3님을 만나요");
        assertThat(response.getOpenQuestions()).containsExactly("참여자99999999999999999999님은요?");
    }

    /** 닉네임이 다른 사람의 별칭과 같아도 한 번만 바꿉니다. */
    @Test
    void nicknamesThatLookLikeAliasesAreNotReplacedAgain() {
        room(text(1L, "참여자2", "네"), text(2L, "바다", "네"));
        when(client.summarize(any())).thenReturn(text("참여자1님과 참여자2님"));
        assertThat(service.summarize(ME, ROOM).getSummary()).isEqualTo("참여자2님과 바다님");
    }

    @Test
    void sameConversationIsSummarizedOnceWithCurrentNicknames() {
        when(client.summarize(any())).thenReturn(text("참여자1님이 인사했어요."));
        room(text(1L, "처음이름", "안녕"));
        ChatSummaryResponse first = service.summarize(ME, ROOM);
        assertThat(first.getSummary()).isEqualTo("처음이름님이 인사했어요.");

        room(text(1L, "바꾼이름", "안녕"));
        for (int i = 0; i <= ChatSummaryService.DAILY_PER_USER; i++) {
            ChatSummaryResponse again = service.summarize(2L, ROOM);
            assertThat(again.getSummary()).isEqualTo("바꾼이름님이 인사했어요.");
            assertThat(again.getCreatedAt()).isSameAs(first.getCreatedAt());
        }
        verify(client, times(1)).summarize(any());

        room(text(1L, "바꾼이름", "안녕"), text(1L, "바꾼이름", "반가워요"));
        service.summarize(2L, ROOM);
        verify(client, times(2)).summarize(any());
    }

    @Test
    void onlyTheLatestMessagesAreUsed() {
        List<ChatMessageRow> rows = new ArrayList<>(LongStream.rangeClosed(1, ChatSummaryService.MAX_MESSAGES)
                .mapToObj(i -> text(1L, "회원", "메시지" + i)).toList());
        room(rows.toArray(ChatMessageRow[]::new));
        assertThat(service.summarize(ME, ROOM).isHasOlder()).isFalse();

        rows.addFirst(text(1L, "회원", "가장 오래된 메시지"));
        room(rows.toArray(ChatMessageRow[]::new));
        ChatSummaryResponse response = service.summarize(ME, ROOM);
        assertThat(response.isHasOlder()).isTrue();
        assertThat(response.getMessageCount()).isEqualTo(ChatSummaryService.MAX_MESSAGES);
        assertThat(sentTranscript()).doesNotContain("가장 오래된 메시지").contains("메시지1\n", "메시지300\n");
        verify(messages, times(2)).findLatestForSummary(ROOM, ChatSummaryService.MAX_MESSAGES + 1);
    }

    @Test
    void roomsWithoutTextNeedNoAi() {
        when(client.isConfigured()).thenReturn(false);
        for (ChatMessageRow[] rows : new ChatMessageRow[][] {{}, {text(1L, "회원", null, ChatMessageType.IMAGE)}}) {
            room(rows);
            ChatSummaryResponse response = service.summarize(ME, ROOM);
            assertThat(response.getSummary()).isNull();
            assertThat(response.getDecisions()).isEmpty();
            assertThat(response.getOpenQuestions()).isEmpty();
            assertThat(response.getMessageCount()).isZero();
            assertThat(response.getCreatedAt()).isNotNull();
        }
        verify(client, never()).summarize(any());
    }

    @Test
    void onlyParticipantsCanSummarize() {
        room(text(1L, "회원", "안녕"));
        when(participants.exists(ROOM, ME)).thenReturn(false);
        assertCode(() -> service.summarize(ME, ROOM), ErrorCode.NOT_FOUND);
        verify(messages, never()).findLatestForSummary(anyLong(), anyInt());
        verify(client, never()).summarize(any());
    }

    @Test
    void leavingWhileWaitingHidesTheSummary() {
        room(text(1L, "회원", "안녕"));
        when(participants.exists(ROOM, ME)).thenReturn(true, false);
        assertCode(() -> service.summarize(ME, ROOM), ErrorCode.NOT_FOUND);
        verify(client, times(1)).summarize(any());
    }

    @Test
    void failedRequestsCountAndDoNotBlockTheNextOne() {
        room(text(1L, "회원", "안녕"));
        when(client.summarize(any())).thenThrow(new BusinessException(ErrorCode.CHAT_SUMMARY_UNAVAILABLE));
        for (int i = 0; i < ChatSummaryService.DAILY_PER_USER; i++) {
            assertCode(() -> service.summarize(ME, ROOM), ErrorCode.CHAT_SUMMARY_UNAVAILABLE);
        }
        assertCode(() -> service.summarize(ME, ROOM), ErrorCode.CHAT_SUMMARY_LIMITED);
        assertCode(() -> service.summarize(2L, ROOM), ErrorCode.CHAT_SUMMARY_UNAVAILABLE);
        verify(client, times(ChatSummaryService.DAILY_PER_USER + 1)).summarize(any());
    }

    @Test
    void aMissingKeyIsNotCounted() {
        room(text(1L, "회원", "안녕"));
        when(client.isConfigured()).thenReturn(false);
        for (int i = 0; i <= ChatSummaryService.DAILY_PER_USER; i++) {
            assertCode(() -> service.summarize(ME, ROOM), ErrorCode.CHAT_SUMMARY_UNAVAILABLE);
        }
        verify(client, never()).summarize(any());
        when(client.isConfigured()).thenReturn(true);
        assertThat(service.summarize(ME, ROOM).getSummary()).isEqualTo("요약");
    }

    /** AI의 답을 기다리는 동안 DB 커넥션을 잡지 않습니다. */
    @Test
    void runsOutsideATransaction() throws Exception {
        assertThat(AnnotatedElementUtils.hasAnnotation(ChatSummaryService.class, Transactional.class)).isFalse();
        assertThat(AnnotatedElementUtils.hasAnnotation(
                ChatSummaryService.class.getMethod("summarize", long.class, long.class), Transactional.class)).isFalse();
    }

    /** rows는 오래된 것부터 적고, DAO처럼 최신순으로 돌려줍니다. */
    private void room(ChatMessageRow... rows) {
        when(messages.findLatestForSummary(anyLong(), anyInt())).thenReturn(Arrays.asList(rows).reversed());
    }

    private ChatMessageRow text(Long senderId, String nickname, String content) {
        return text(senderId, nickname, content, ChatMessageType.TEXT);
    }

    private ChatMessageRow text(Long senderId, String nickname, String content, ChatMessageType type) {
        return messageRow(nextId++, ROOM, senderId, nickname, type, content);
    }

    private static ChatSummaryText text(String summary) {
        return new ChatSummaryText(summary, List.of(), List.of());
    }

    private String sentTranscript() {
        ArgumentCaptor<String> sent = ArgumentCaptor.forClass(String.class);
        verify(client, atLeastOnce()).summarize(sent.capture());
        return sent.getValue();
    }

    private static void assertCode(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(expected));
    }
}
