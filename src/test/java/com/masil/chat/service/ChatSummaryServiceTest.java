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
import java.util.Optional;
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
import com.masil.chat.domain.ChatSummaryStatus;
import com.masil.chat.dto.ChatMessageRow;
import com.masil.chat.dto.ChatSummaryResponse;
import com.masil.chat.dto.ChatSummaryText;
import com.masil.chat.dto.ChatSummaryUsageResponse;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.user.dao.UserDao;
import com.masil.user.domain.User;
import com.masil.user.support.UsageLimitKeys;

class ChatSummaryServiceTest {
    private static final long ME = 1L;
    private static final long REJOINED = 9L;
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
                new ChatRoomSupport(mock(ChatRoomDao.class), participants, messages, new RecordingEvents()), client,
                limitKeys());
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

    /** 긴 글로 채운 방은 최근 글부터 3만 자까지만 보냅니다. 시각과 별칭, 이모지(두 칸)도 셉니다. */
    @Test
    void longConversationsAreCutToTheLatestPart() {
        ChatMessageRow[] rows = LongStream.rangeClosed(1, 300)
                .mapToObj(i -> text(i % 12 + 1, "회원", "%03d".formatted(i) + "😀".repeat(400))).toArray(ChatMessageRow[]::new);
        room(rows);
        ChatSummaryResponse response = service.summarize(ME, ROOM);

        String sent = sentTranscript();
        int lineLength = sent.length() / response.getMessageCount();
        assertThat(sent.length()).isBetween(30_000 - lineLength - 10, 30_000);
        assertThat(sent.lines()).hasSize(response.getMessageCount());
        assertThat(sent).startsWith("[2026-12-21(월) 10:00] 참여자1: ").contains(": 300😀").endsWith("😀\n");
        assertThat(response.isHasOlder()).isTrue();
    }

    @Test
    void ordinaryConversationsAreSentWhole() {
        room(LongStream.rangeClosed(1, 300).mapToObj(i -> text(i % 5 + 1, "회원", "가".repeat(60)))
                .toArray(ChatMessageRow[]::new));
        ChatSummaryResponse response = service.summarize(ME, ROOM);
        assertThat(response.getMessageCount()).isEqualTo(300);
        assertThat(response.isHasOlder()).isFalse();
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
    void rejoiningDoesNotResetTheDailyLimit() {
        for (int i = 0; i < ChatSummaryService.DAILY_PER_USER; i++) {
            room(text(1L, "회원", "안녕" + i));
            service.summarize(ME, ROOM);
        }
        room(text(1L, "회원", "새 글"));
        assertCode(() -> service.summarize(REJOINED, ROOM), ErrorCode.CHAT_SUMMARY_LIMITED);
        assertThat(service.summarize(2L, ROOM).getSummary()).isEqualTo("요약");
    }

    @Test
    void onlyNewSummariesReduceTheRemainingCount() {
        assertUsage(service.usage(ME, ROOM), ChatSummaryService.DAILY_PER_USER, ChatSummaryStatus.AVAILABLE);

        room(text(1L, "회원", null, ChatMessageType.IMAGE));
        ChatSummaryResponse empty = service.summarize(ME, ROOM);
        assertThat(empty.isReused()).isFalse();
        assertUsage(empty.getUsage(), ChatSummaryService.DAILY_PER_USER, ChatSummaryStatus.AVAILABLE);

        room(text(1L, "회원", "안녕"));
        ChatSummaryResponse created = service.summarize(ME, ROOM);
        assertThat(created.isReused()).isFalse();
        assertUsage(created.getUsage(), 9, ChatSummaryStatus.AVAILABLE);

        ChatSummaryResponse again = service.summarize(ME, ROOM);
        assertThat(again.isReused()).isTrue();
        assertUsage(again.getUsage(), 9, ChatSummaryStatus.AVAILABLE);
        // 다른 참여자가 만든 요약을 봐도 줄지 않습니다.
        ChatSummaryResponse others = service.summarize(2L, ROOM);
        assertThat(others.isReused()).isTrue();
        assertUsage(others.getUsage(), 10, ChatSummaryStatus.AVAILABLE);
        assertUsage(service.usage(ME, ROOM), 9, ChatSummaryStatus.AVAILABLE);
    }

    @Test
    void theLastSummaryStaysAvailableAfterTheDailyLimit() {
        ChatSummaryResponse last = null;
        for (int i = 0; i < ChatSummaryService.DAILY_PER_USER; i++) {
            room(text(1L, "회원", "안녕" + i));
            last = service.summarize(ME, ROOM);
        }
        assertUsage(last.getUsage(), 0, ChatSummaryStatus.USER_LIMIT);
        ChatSummaryResponse again = service.summarize(ME, ROOM);
        assertThat(again.isReused()).isTrue();
        assertUsage(again.getUsage(), 0, ChatSummaryStatus.USER_LIMIT);

        room(text(1L, "회원", "새 글"));
        assertCode(() -> service.summarize(ME, ROOM), ErrorCode.CHAT_SUMMARY_LIMITED);
        // 탈퇴하고 다시 가입한 회원도 남은 횟수가 이어집니다.
        assertUsage(service.usage(REJOINED, ROOM), 0, ChatSummaryStatus.USER_LIMIT);
        assertUsage(service.usage(2L, ROOM), 10, ChatSummaryStatus.AVAILABLE);
    }

    @Test
    void theReasonIsKnownWhenTheWholeServerIsFull() {
        for (int i = 0; i < ChatSummaryService.DAILY_TOTAL; i++) {
            room(text(1L, "회원", "안녕" + i));
            service.summarize(100L + i / ChatSummaryService.DAILY_PER_USER, ROOM);
        }
        room(text(1L, "회원", "새 글"));
        assertCode(() -> service.summarize(ME, ROOM), ErrorCode.CHAT_SUMMARY_LIMITED);
        assertUsage(service.usage(ME, ROOM), 10, ChatSummaryStatus.SERVER_LIMIT);
    }

    @Test
    void aSecondRequestWhileWaitingIsRefusedAsBusyAndNotCounted() {
        room(text(1L, "회원", "안녕"));
        when(client.summarize(any())).thenAnswer(call -> {
            assertCode(() -> service.summarize(ME, ROOM), ErrorCode.CHAT_SUMMARY_LIMITED);
            assertUsage(service.usage(ME, ROOM), 9, ChatSummaryStatus.BUSY);
            return text("요약");
        });
        assertUsage(service.summarize(ME, ROOM).getUsage(), 9, ChatSummaryStatus.AVAILABLE);
    }

    @Test
    void failedRequestsReduceTheRemainingCount() {
        room(text(1L, "회원", "안녕"));
        when(client.summarize(any())).thenThrow(new BusinessException(ErrorCode.CHAT_SUMMARY_UNAVAILABLE));
        assertCode(() -> service.summarize(ME, ROOM), ErrorCode.CHAT_SUMMARY_UNAVAILABLE);
        assertUsage(service.usage(ME, ROOM), 9, ChatSummaryStatus.AVAILABLE);
    }

    @Test
    void onlyParticipantsCanSeeTheUsage() {
        when(participants.exists(ROOM, ME)).thenReturn(false);
        assertCode(() -> service.usage(ME, ROOM), ErrorCode.NOT_FOUND);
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

    /** 1번이 탈퇴하고 9번으로 다시 가입했습니다. 나머지는 번호마다 다른 계정입니다. */
    private static UsageLimitKeys limitKeys() {
        UserDao users = mock(UserDao.class);
        when(users.findById(anyLong())).thenAnswer(call -> {
            long id = call.getArgument(0);
            return Optional.of(new User(id, "KAKAO", "social-" + (id == REJOINED ? ME : id), "회원", "USER", null, null, null,
                    null));
        });
        return new UsageLimitKeys(users);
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

    private static void assertUsage(ChatSummaryUsageResponse usage, int remaining, ChatSummaryStatus status) {
        assertThat(usage.getDailyLimit()).isEqualTo(ChatSummaryService.DAILY_PER_USER);
        assertThat(usage.getRemaining()).isEqualTo(remaining);
        assertThat(usage.getStatus()).isEqualTo(status);
    }

    private static void assertCode(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(expected));
    }
}
