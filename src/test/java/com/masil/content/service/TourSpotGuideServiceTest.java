package com.masil.content.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.content.client.SpotGuideWriter;
import com.masil.content.client.TourApiClient;
import com.masil.content.dao.TourSpotDao;
import com.masil.content.dto.SpotGuide;
import com.masil.content.dto.SpotTaste;
import com.masil.content.dto.TourApiDetail;
import com.masil.content.dto.TourSpotDetail;
import com.masil.content.dto.TourSpotUsage;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.user.dao.UserDao;
import com.masil.user.domain.User;
import com.masil.user.support.UsageLimitKeys;

class TourSpotGuideServiceTest {
    private static final long USER = 1L;
    private static final long REJOINED = 9L;
    private static final long SPOT = 21L;
    private static final String OVERVIEW = "섬을 한눈에 볼 수 있는 해안 전망 공원이다. ".repeat(3);
    private final TourSpotDao dao = mock(TourSpotDao.class);
    private final TourApiClient tourApi = mock(TourApiClient.class);
    private final SpotGuideWriter writer = mock(SpotGuideWriter.class);
    private final SpotTasteService tastes = mock(SpotTasteService.class);
    private final SpotTaste taste = SpotTaste.builder().placeCount(4).build();
    private final TourSpotDetail spot = new TourSpotDetail();
    private final SpotGuide guide = new SpotGuide("유리 바닥 아래로 바다가 보여요",
            List.of(new SpotGuide.Highlight("스카이워크", "바다 위를 걸어요")),
            List.of("사진을 찍고 싶은 분"));
    private TourSpotGuideService service;

    @BeforeEach
    void setUp() {
        set("spotId", SPOT);
        set("contentId", "126508");
        set("title", "일출공원");
        set("overview", OVERVIEW);
        set("homepage", "");
        set("contentTypeId", 12);
        set("usageInfo", "{\"items\":[{\"label\":\"주차\",\"value\":\"가능\"}]}");
        set("photos", "[]");
        when(dao.findVisibleDetail(SPOT)).thenReturn(Optional.of(spot));
        when(writer.isConfigured()).thenReturn(true);
        when(writer.write(anyString(), anyString(), any())).thenReturn(Optional.of(guide));
        when(tastes.find(anyLong(), any(), any())).thenReturn(taste);
        service = service(300);
    }

    @Test
    void writesOnceThenReadsTheSavedOne() {
        assertGuide();
        ArgumentCaptor<String> saved = ArgumentCaptor.forClass(String.class);
        verify(dao).updateAiGuide(eq(SPOT), eq(OVERVIEW), saved.capture());

        set("aiGuide", saved.getValue());
        assertGuide();
        ArgumentCaptor<TourSpotUsage> usage = ArgumentCaptor.forClass(TourSpotUsage.class);
        verify(writer, times(1)).write(eq("일출공원"), eq(OVERVIEW), usage.capture());
        assertThat(usage.getValue().getItems()).extracting("label").containsExactly("주차");
        verify(tourApi, never()).detail(anyString());
    }

    @Test
    void readsTheOverviewFirstWhenNobodyHasOpenedTheDetail() {
        set("overview", null);
        set("homepage", null);
        when(tourApi.detail("126508")).thenReturn(Optional.of(new TourApiDetail(OVERVIEW, "")));
        assertGuide();
        verify(writer).write(eq("일출공원"), eq(OVERVIEW), any());
    }

    @Test
    void neverAsksTheAiWithoutEnoughTextOrAKey() {
        for (String overview : new String[] {null, "", "가".repeat(TourSpotGuideService.MIN_OVERVIEW_LENGTH - 1)}) {
            set("overview", overview);
            assertUnavailable(() -> service.getGuide(USER, SPOT));
        }
        set("overview", OVERVIEW);
        when(writer.isConfigured()).thenReturn(false);
        assertUnavailable(() -> service.getGuide(USER, SPOT));
        verify(writer, never()).write(any(), any(), any());

        when(dao.findVisibleDetail(99L)).thenReturn(Optional.empty());
        assertCode(() -> service.getGuide(USER, 99L), ErrorCode.PLACE_NOT_FOUND);
    }

    @Test
    void failedAnswersAreNotSavedButCount() {
        service = service(2);
        when(writer.write(anyString(), anyString(), any())).thenReturn(Optional.empty());
        assertUnavailable(() -> service.getGuide(USER, SPOT));
        assertUnavailable(() -> service.getGuide(2L, SPOT));
        assertUnavailable(() -> service.getGuide(3L, SPOT));
        verify(writer, times(2)).write(anyString(), anyString(), any());
        verify(dao, never()).updateAiGuide(anyLong(), anyString(), anyString());
    }

    @Test
    void rejoiningDoesNotResetTheDailyLimit() {
        for (int i = 0; i < TourSpotGuideService.DAILY_LIMIT; i++) {
            assertGuide();
        }
        assertUnavailable(() -> service.getGuide(REJOINED, SPOT));
        assertThat(service.getGuide(2L, SPOT).getHeadline()).isEqualTo(guide.getHeadline());
    }

    @Test
    void aFailedSaveOrABrokenSavedGuideStillShowsAGuide() {
        set("aiGuide", "[1]");
        doThrow(new DataAccessResourceFailureException("down")).when(dao)
                .updateAiGuide(anyLong(), anyString(), anyString());
        assertGuide();
    }

    @Test
    void theTasteIsPerMemberAndNeverSaved() {
        service.getGuide(USER, SPOT);
        ArgumentCaptor<String> saved = ArgumentCaptor.forClass(String.class);
        verify(dao).updateAiGuide(eq(SPOT), eq(OVERVIEW), saved.capture());
        assertThat(saved.getValue()).doesNotContain("taste");
        verify(tastes).find(USER, spot, OVERVIEW);

        set("aiGuide", saved.getValue());
        service.getGuide(2L, SPOT);
        verify(tastes).find(2L, spot, OVERVIEW);
    }

    @Test
    void theGuideIsShownEvenIfTheTasteCannotBeRead() {
        when(tastes.find(anyLong(), any(), any())).thenThrow(new DataAccessResourceFailureException("down"));
        var answer = service.getGuide(USER, SPOT);
        assertThat(answer.getHeadline()).isEqualTo(guide.getHeadline());
        assertThat(answer.getTaste()).isNull();
    }

    private void assertGuide() {
        var answer = service.getGuide(USER, SPOT);
        assertThat(answer.getHeadline()).isEqualTo(guide.getHeadline());
        assertThat(answer.getHighlights()).usingRecursiveComparison().isEqualTo(guide.getHighlights());
        assertThat(answer.getRecommendedFor()).isEqualTo(guide.getRecommendedFor());
        assertThat(answer.getTaste()).isSameAs(taste);
    }

    private TourSpotGuideService service(int dailyTotal) {
        return new TourSpotGuideService(new TourSpotService(dao, tourApi), dao, writer, tastes, limitKeys(),
                dailyTotal);
    }

    /** 1번이 탈퇴하고 9번으로 다시 가입했습니다. 나머지는 번호마다 다른 계정입니다. */
    private static UsageLimitKeys limitKeys() {
        UserDao users = mock(UserDao.class);
        when(users.findById(anyLong())).thenAnswer(call -> {
            long id = call.getArgument(0);
            return Optional.of(new User(id, "KAKAO", "social-" + (id == REJOINED ? USER : id), "회원", "USER", null, null, null,
                    null));
        });
        return new UsageLimitKeys(users);
    }

    private void set(String field, Object value) {
        ReflectionTestUtils.setField(spot, field, value);
    }

    private static void assertUnavailable(ThrowingCallable call) {
        assertCode(call, ErrorCode.PLACE_GUIDE_UNAVAILABLE);
    }

    private static void assertCode(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(expected));
    }
}
