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
import java.util.Optional;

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
