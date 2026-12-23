package com.masil.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionOperations;

import com.masil.chat.service.ChatWithdrawalService;
import com.masil.file.service.FileService;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.guide.service.GuideRecruitService;
import com.masil.localpost.service.LikeService;
import com.masil.user.dao.UserDao;
import com.masil.user.domain.User;

class UserServiceSignUpTest {
    private static final LocalDateTime AGREED_AT = LocalDateTime.of(2026, 12, 15, 10, 30);

    private UserDao dao;
    private UserService service;
    private final Set<String> takenNicknames = new HashSet<>();
    private User inserted;

    @BeforeEach
    void setUp() {
        dao = mock(UserDao.class);
        service = new UserService(dao, mock(FileService.class), mock(LikeService.class),
                mock(ChatWithdrawalService.class), mock(GuideRecruitService.class),
                TransactionOperations.withoutTransaction());
        // Behaves like the users table: a taken nickname is a unique-key violation, otherwise the row is stored.
        doAnswer(call -> {
            String nickname = call.getArgument(2);
            if (!takenNicknames.add(nickname)) {
                throw new DuplicateKeyException("duplicate nickname");
            }
            inserted = new User(1L, call.getArgument(0), call.getArgument(1), nickname, "USER",
                    call.getArgument(3), call.getArgument(4), null, null);
            return null;
        }).when(dao).insert(anyString(), anyString(), anyString(), any(), any());
        when(dao.findNicknames(anyString(), anyInt())).thenAnswer(call -> takenNicknames.stream()
                .filter(name -> name.startsWith(call.getArgument(0)) && name.length() == (int) call.getArgument(1))
                .toList());
        when(dao.existsNicknameOfOtherUser(anyString(), anyLong()))
                .thenAnswer(call -> takenNicknames.contains(call.getArgument(0)));
        when(dao.findByProvider(anyString(), anyString())).thenAnswer(call -> Optional.ofNullable(inserted));
    }

    @Test
    void storesUppercaseProviderAndAgreementTimes() {
        User user = service.signUp("kakao", "kakao-1", "새회원", AGREED_AT, AGREED_AT.plusSeconds(1));

        assertThat(user.getProvider()).isEqualTo("KAKAO");
        assertThat(user.getProviderUserId()).isEqualTo("kakao-1");
        assertThat(user.getTermsAgreedAt()).isEqualTo(AGREED_AT);
        assertThat(user.getPrivacyAgreedAt()).isEqualTo(AGREED_AT.plusSeconds(1));
    }

    @Test
    void missingOrTooShortNameFallsBackToDefault() {
        assertThat(nicknameFor(null)).isEqualTo("마실회원");
        assertThat(nicknameFor("")).isEqualTo("마실회원");
        assertThat(nicknameFor("!@ #")).isEqualTo("마실회원");
        assertThat(nicknameFor("a")).isEqualTo("마실회원");
        assertThat(nicknameFor("ab")).isEqualTo("ab");
    }

    @Test
    void keepsOnlyHangulLettersAndDigits() {
        assertThat(nicknameFor("마실 user_01!")).isEqualTo("마실user01");
    }

    /** 한글로 분류되지만 보이지 않거나 완성된 글자와 똑같이 보이는 문자는 쓸 수 없습니다. */
    @Test
    void invisibleAndLookalikeHangulIsNotAllowed() {
        assertThat(nicknameFor("\u3164\u3164\u3164")).isEqualTo("마실회원");
        assertThat(nicknameFor("마실\u3164\u115F")).isEqualTo("마실");
        for (String nickname : new String[] {"\u3164\u3164", "마실\u3164", "\u1106\u1161\u1109\u1175\u11AF", "마실\uFFA0"}) {
            assertThatThrownBy(() -> service.checkNickname(1L, nickname)).isInstanceOfSatisfying(BusinessException.class,
                    ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.INVALID_NICKNAME));
        }
        assertThat(service.checkNickname(1L, "마실ㅋㅋㅠ").isAvailable()).isTrue();
    }

    @Test
    void longNameIsCutToTwelveCharacters() {
        assertThat(nicknameFor("가나다라마바사아자차카타")).isEqualTo("가나다라마바사아자차카타");
        assertThat(nicknameFor("가나다라마바사아자차카타파하")).isEqualTo("가나다라마바사아자차카타");
    }

    @Test
    void suffixShortensTheBaseToStayWithinTwelveCharacters() {
        takenNicknames.add("가나다라마바사아자차카타");

        String nickname = nicknameFor("가나다라마바사아자차카타파");

        assertThat(nickname).isEqualTo("가나다라마바사아자차#1").hasSize(12);
    }

    @Test
    void twoDigitSuffixShortensTheBaseFurther() {
        takenNicknames.add("가나다라마바사아자차카타");
        for (int sequence = 1; sequence <= 9; sequence++) {
            takenNicknames.add("가나다라마바사아자차#" + sequence);
        }

        String nickname = nicknameFor("가나다라마바사아자차카타");

        assertThat(nickname).isEqualTo("가나다라마바사아자#10").hasSize(12);
    }

    @Test
    void shortBaseKeepsItsFullLengthWithSuffix() {
        takenNicknames.add("마실회원");

        assertThat(nicknameFor(null)).isEqualTo("마실회원#1");
    }

    /** 쓰인 번호를 먼저 읽어, 번호마다 INSERT를 실패해 보지 않습니다. 중간에 빈 번호가 있으면 가장 작은 것을 씁니다. */
    @Test
    void smallestFreeNumberIsUsedWithoutFailedInserts() {
        takenNicknames.add("마실회원");
        for (int sequence = 1; sequence <= 1_000; sequence++) {
            takenNicknames.add("마실회원#" + sequence);
        }

        assertThat(nicknameFor(null)).isEqualTo("마실회원#1001");
        verify(dao, times(1)).insert(anyString(), anyString(), anyString(), any(), any());

        takenNicknames.remove("마실회원#37");
        assertThat(nicknameFor(null)).isEqualTo("마실회원#37");
    }

    /** 번호를 읽은 뒤에 다른 사람이 먼저 쓰면 다음 번호로 넘어갑니다. */
    @Test
    void numberTakenAfterTheLookupIsSkipped() {
        takenNicknames.addAll(List.of("마실회원", "마실회원#1", "마실회원#2"));
        when(dao.findNicknames(anyString(), anyInt())).thenReturn(List.of("마실회원#1"));

        assertThat(nicknameFor(null)).isEqualTo("마실회원#3");
    }

    @Test
    void noFreeNumberIsAConflict() {
        takenNicknames.add("마실회원");
        for (int sequence = 1; sequence < 10_000; sequence++) {
            takenNicknames.add("마실회원#" + sequence);
        }

        assertThatThrownBy(() -> nicknameFor(null)).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NICKNAME_GENERATION_FAILED));
    }

    @Test
    void existingAccountIsReturnedWithoutInsert() {
        inserted = new User(9L, "KAKAO", "kakao-1", "기존회원", "USER", AGREED_AT, AGREED_AT, null, null);

        User user = service.signUp("kakao", "kakao-1", "새회원", AGREED_AT, AGREED_AT);

        assertThat(user.getUserId()).isEqualTo(9L);
        verify(dao, never()).insert(anyString(), anyString(), anyString(), any(), any());
    }

    @Test
    void invalidProviderUserIdIsRejected() {
        assertThatThrownBy(() -> service.signUp("kakao", " ", "새회원", AGREED_AT, AGREED_AT))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.UNAUTHORIZED));
        assertThatThrownBy(() -> service.findBySocial("kakao", "x".repeat(101)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.UNAUTHORIZED));
    }

    @Test
    void findBySocialLooksUpWithUppercaseProvider() {
        service.findBySocial("google", "google-1");

        verify(dao).findByProvider("GOOGLE", "google-1");
    }

    /** 신규 계정 하나를 가입시키고, 다음 호출에 영향을 주지 않도록 만든 닉네임은 다시 비워 둡니다. */
    private String nicknameFor(String profileName) {
        inserted = null;
        String nickname = service.signUp("kakao", "kakao-1", profileName, AGREED_AT, AGREED_AT).getNickname();
        takenNicknames.remove(nickname);
        return nickname;
    }
}
