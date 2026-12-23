package com.masil.content.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.content.client.TourApiClient;
import com.masil.content.dao.TourSpotDao;
import com.masil.content.dto.NearbySpot;
import com.masil.content.dto.TourApiDetail;
import com.masil.content.dto.TourSpotCache;
import com.masil.content.dto.TourSpotDetail;
import com.masil.content.dto.TourSpotDetailResponse;
import com.masil.content.dto.TourSpotUsage;

class TourSpotServiceTest {
    private static final TourSpotUsage USAGE = new TourSpotUsage(null, null,
            List.of(new TourSpotUsage.Item("주차", "가능")));
    private final TourSpotDao dao = mock(TourSpotDao.class);
    private final TourApiClient tourApi = mock(TourApiClient.class);
    private final TourSpotService service = new TourSpotService(dao, tourApi);
    private final TourSpotDetail spot = new TourSpotDetail();

    @BeforeEach
    void setUp() {
        set("spotId", 21L);
        set("contentId", "126508");
        set("contentTypeId", 12);
        set("firstImage", "https://a.kr/cms/resource_photo/43/3345243_image2_1.jpg");
        when(dao.findVisibleDetail(21L)).thenReturn(Optional.of(spot));
        when(tourApi.detail(anyString())).thenReturn(Optional.empty());
        when(tourApi.usage(anyString(), anyInt())).thenReturn(Optional.empty());
        when(tourApi.photos(anyString())).thenReturn(Optional.empty());
    }

    @Test
    void savesWhatWasReadAndThenNeverAsksAgain() {
        when(tourApi.detail("126508")).thenReturn(Optional.of(new TourApiDetail("설명", "https://example.com/")));
        when(tourApi.usage("126508", 12)).thenReturn(Optional.of(USAGE));
        when(tourApi.photos("126508")).thenReturn(Optional.of(List.of(
                "https://a.kr/cms/resource/43/3345243_image2_1.JPG", "https://a.kr/cms/resource/44/2_image2_1.jpg")));
        assertComplete(service.getDetail(21L));

        ArgumentCaptor<TourSpotCache> saved = ArgumentCaptor.forClass(TourSpotCache.class);
        verify(dao).updateDetailIfEmpty(eq(21L), saved.capture());
        set("overview", saved.getValue().getOverview());
        set("homepage", saved.getValue().getHomepage());
        set("usageInfo", saved.getValue().getUsageInfo());
        set("photos", saved.getValue().getPhotos());
        clearInvocations(tourApi);
        assertComplete(service.getDetail(21L));
        verifyNoInteractions(tourApi);
    }

    private static void assertComplete(TourSpotDetailResponse response) {
        assertThat(response.getOverview()).isEqualTo("설명");
        assertThat(response.getHomepage()).isEqualTo("https://example.com/");
        assertThat(response.isOverviewUnavailable()).isFalse();
        assertThat(response.getUsage()).usingRecursiveComparison().isEqualTo(USAGE);
        assertThat(response.getPhotos()).as("폴더만 다른 대표 사진은 한 번만").containsExactly(
                "https://a.kr/cms/resource_photo/43/3345243_image2_1.jpg", "https://a.kr/cms/resource/44/2_image2_1.jpg");
    }

    /** 소개글이 원래 없는 곳도 한 번만 묻습니다. 응답은 받지 못했을 때와 같습니다. */
    @Test
    void missingOverviewIsRememberedButStillReportedAsUnavailable() {
        when(tourApi.detail("126508")).thenReturn(Optional.of(new TourApiDetail(null, "")));
        when(tourApi.usage("126508", 12)).thenReturn(Optional.of(USAGE));
        when(tourApi.photos("126508")).thenReturn(Optional.of(List.of()));
        TourSpotDetailResponse first = service.getSpot(21L);
        assertThat(first.getOverview()).isNull();
        assertThat(first.isOverviewUnavailable()).isTrue();

        ArgumentCaptor<TourSpotCache> saved = ArgumentCaptor.forClass(TourSpotCache.class);
        verify(dao).updateDetailIfEmpty(eq(21L), saved.capture());
        assertThat(saved.getValue().getOverview()).isEmpty();
        set("overview", saved.getValue().getOverview());
        set("homepage", saved.getValue().getHomepage());
        set("usageInfo", saved.getValue().getUsageInfo());
        set("photos", saved.getValue().getPhotos());
        clearInvocations(tourApi);

        assertThat(service.getSpot(21L)).usingRecursiveComparison().isEqualTo(first);
        verifyNoInteractions(tourApi);
    }

    /** 같은 곳을 한꺼번에 열어도 TourAPI는 종류마다 한 번만 부릅니다. */
    @Test
    void simultaneousViewsShareOneRequest() throws Exception {
        CountDownLatch answer = new CountDownLatch(1);
        when(tourApi.detail("126508")).thenAnswer(call -> {
            answer.await(10, TimeUnit.SECONDS);
            return Optional.of(new TourApiDetail("설명", ""));
        });
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var views = IntStream.range(0, 20)
                    .mapToObj(i -> CompletableFuture.supplyAsync(() -> service.getDetail(21L), pool)).toList();
            Thread.sleep(300);
            answer.countDown();
            for (var view : views) {
                assertThat(view.get(10, TimeUnit.SECONDS).getOverview()).isEqualTo("설명");
            }
        }
        verify(tourApi).detail("126508");
        verify(tourApi).usage("126508", 12);
        verify(tourApi).photos("126508");
        verify(dao).updateDetailIfEmpty(eq(21L), any());
        assertThat((Map<?, ?>) ReflectionTestUtils.getField(service, "loading")).isEmpty();
    }

    /** 앞선 요청이 저장하기 전에 읽은 요청은, 그 요청이 끝난 뒤라도 저장된 값을 다시 읽어 씁니다. */
    @Test
    void viewThatReadBeforeTheSaveDoesNotAskAgain() {
        TourSpotDetail saved = new TourSpotDetail();
        for (var field : Map.of("spotId", 21L, "contentId", "126508", "contentTypeId", 12, "overview", "저장됨",
                "homepage", "", "usageInfo", "{\"items\":[]}", "photos", "[]").entrySet()) {
            ReflectionTestUtils.setField(saved, field.getKey(), field.getValue());
        }
        when(dao.findVisibleDetail(21L)).thenReturn(Optional.of(spot), Optional.of(saved));
        assertThat(service.getSpot(21L).getOverview()).isEqualTo("저장됨");
        verifyNoInteractions(tourApi);
    }

    /** 함께 기다리던 요청은 앞선 요청이 예외로 끝나도 저장된 값으로 답합니다. */
    @Test
    void failureOfTheSharedRequestDoesNotSpread() throws Exception {
        set("usageInfo", "{\"items\":[]}");
        CountDownLatch fail = new CountDownLatch(1);
        when(tourApi.detail("126508")).thenAnswer(call -> {
            fail.await(10, TimeUnit.SECONDS);
            throw new IllegalStateException("broken");
        });
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var views = IntStream.range(0, 5)
                    .mapToObj(i -> CompletableFuture.supplyAsync(() -> service.getSpot(21L), pool)).toList();
            Thread.sleep(300);
            fail.countDown();
            int answered = 0;
            for (var view : views) {
                try {
                    TourSpotDetailResponse response = view.get(10, TimeUnit.SECONDS);
                    assertThat(response.isOverviewUnavailable()).isTrue();
                    assertThat(response.getUsage().getItems()).isEmpty();
                    answered++;
                } catch (ExecutionException expected) {
                    // 직접 부른 요청입니다.
                }
            }
            assertThat(answered).isEqualTo(4);
        }
        assertThat((Map<?, ?>) ReflectionTestUtils.getField(service, "loading")).isEmpty();
    }

    @Test
    void asksOnlyForWhatIsMissing() {
        set("overview", "저장한 설명");
        set("usageInfo", "{\"items\":[]}");
        set("photos", "[]");
        when(tourApi.detail("126508")).thenReturn(Optional.of(new TourApiDetail("새 설명", "")));
        TourSpotDetailResponse response = service.getDetail(21L);
        assertThat(response.getOverview()).isEqualTo("저장한 설명");
        assertThat(response.getHomepage()).isNull();
        assertThat(response.getUsage().getItems()).isEmpty();
        verify(tourApi, never()).usage(anyString(), anyInt());
        verify(tourApi, never()).photos(anyString());
    }

    @Test
    void theDetailIsShownEvenIfTourApiOrTheSaveFails() {
        TourSpotDetailResponse response = service.getDetail(21L);
        assertThat(response.isOverviewUnavailable()).isTrue();
        assertThat(response.getUsage()).isNull();
        assertThat(response.getPhotos()).containsExactly(spot.getFirstImage());
        verify(dao, never()).updateDetailIfEmpty(anyLong(), any());

        set("firstImage", "");
        when(tourApi.usage("126508", 12)).thenReturn(Optional.of(USAGE));
        doThrow(new DataAccessResourceFailureException("down")).when(dao).updateDetailIfEmpty(anyLong(), any());
        response = service.getDetail(21L);
        assertThat(response.getUsage()).isSameAs(USAGE);
        assertThat(response.getPhotos()).isEmpty();
    }

    @Test
    void looksForNearbyPlacesOnlyWhenTheLocationIsKnown() {
        NearbySpot sight = new NearbySpot();
        NearbySpot food = new NearbySpot();
        BigDecimal mapx = new BigDecimal("129.0");
        BigDecimal mapy = new BigDecimal("35.1");
        set("mapx", mapx);
        set("mapy", mapy);
        when(dao.findNearby(21L, mapx, mapy, List.of(12, 14, 28), 4)).thenReturn(List.of(sight));
        when(dao.findNearby(21L, mapx, mapy, List.of(39), 4)).thenReturn(List.of(food));
        assertThat(service.getDetail(21L).getNearbySights()).containsExactly(sight);
        assertThat(service.getDetail(21L).getNearbyFoods()).containsExactly(food);

        clearInvocations(dao);
        set("mapx", new BigDecimal("0.0000000"));
        assertThat(service.getDetail(21L).getNearbySights()).isEmpty();
        set("mapx", null);
        assertThat(service.getDetail(21L).getNearbyFoods()).isEmpty();
        verify(dao, never()).findNearby(anyLong(), any(), any(), any(), anyInt());
    }

    private void set(String field, Object value) {
        ReflectionTestUtils.setField(spot, field, value);
    }
}
