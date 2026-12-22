package com.masil.content.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.content.client.TourApiClient;
import com.masil.content.dao.RegionDao;
import com.masil.content.dao.TourSpotDao;
import com.masil.content.dao.TourSyncLogDao;
import com.masil.content.dto.RegionRow;
import com.masil.content.dto.TourApiItem;
import com.masil.content.dto.TourApiPage;
import com.masil.content.dto.TourSpotUpsert;
import com.masil.content.dto.TourSyncLogStart;

class TourInitialLoadServiceTest {
    private TourApiClient tourApi;
    private TourSpotDao tourSpotDao;
    private TourSyncLogDao syncLogDao;
    private TourInitialLoadService service;

    @BeforeEach
    void setUp() {
        tourApi = mock(TourApiClient.class);
        RegionDao regionDao = mock(RegionDao.class);
        tourSpotDao = mock(TourSpotDao.class);
        syncLogDao = mock(TourSyncLogDao.class);
        service = new TourInitialLoadService(tourApi, regionDao, tourSpotDao, syncLogDao);

        when(tourApi.isConfigured()).thenReturn(true);
        when(regionDao.findAll()).thenReturn(List.of(region("11", "11", "서울특별시", null, 1),
                region("11620", "11", "", "관악구", 2)));
        // 다른 유형은 빈 페이지입니다.
        when(tourApi.areaBasedList(anyInt(), anyInt(), anyInt())).thenReturn(new TourApiPage(0, List.of()));
        doAnswer(invocation -> {
            TourSyncLogStart start = invocation.getArgument(0);
            ReflectionTestUtils.setField(start, "syncId", 5L);
            return null;
        }).when(syncLogDao).insertRunning(any());
    }

    @Test
    void loadsEveryPageAndCountsInsertedUpdatedAndSkipped() {
        // 관광지(12)는 3건이라 2건씩 두 페이지입니다. 한 건은 지역을 알 수 없습니다.
        when(tourApi.areaBasedList(12, 1, TourInitialLoadService.PAGE_SIZE)).thenReturn(new TourApiPage(3,
                List.of(item("100", "11", "620", ""), item("101", "", "", ""))));
        when(tourApi.areaBasedList(12, 2, TourInitialLoadService.PAGE_SIZE)).thenReturn(new TourApiPage(3,
                List.of(item("102", "11", "", "서울특별시 중구"))));
        when(tourSpotDao.findExistingContentIds(anyList())).thenAnswer(invocation ->
                invocation.<List<String>>getArgument(0).contains("100") ? List.of("100") : List.of());

        var result = service.load();

        assertThat(result.getInserted()).isEqualTo(1);
        assertThat(result.getUpdated()).isEqualTo(1);
        assertThat(result.getSkipped()).isEqualTo(1);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<TourSpotUpsert>> saved = ArgumentCaptor.forClass(List.class);
        verify(tourSpotDao, org.mockito.Mockito.times(2)).upsertSpots(saved.capture());
        List<TourSpotUpsert> rows = new ArrayList<>();
        saved.getAllValues().forEach(rows::addAll);
        assertThat(rows).extracting(TourSpotUpsert::getContentId, TourSpotUpsert::getRegionCode)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("100", "11620"),
                        org.assertj.core.groups.Tuple.tuple("102", "11"));
        verify(tourApi, never()).areaBasedList(12, 3, TourInitialLoadService.PAGE_SIZE);
        verify(syncLogDao).finish(5L, "SUCCESS", 1, 1, 0, "지역을 식별할 수 없어 제외: 1건");
    }

    @Test
    void convertsFieldsForStorage() {
        TourApiItem item = TourApiItem.builder().contentId("126917").contentTypeId("12").title("자운암")
                .addr1("서울특별시 관악구").addr2("").mapx("126.9538530000").mapy("37.4490170000")
                .firstImage("").tel("가".repeat(150)).modifiedTime("20261214174653")
                .lDongRegnCd("11").lDongSignguCd("620").build();

        TourSpotUpsert row = TourInitialLoadService.toRow(item, 12,
                new com.masil.content.support.RegionResolver(List.of(region("11620", "11", "", "관악구", 2),
                        region("11", "11", "서울특별시", null, 1))));

        assertThat(row.getRegionCode()).isEqualTo("11620");
        assertThat(row.getMapx()).isEqualByComparingTo(new BigDecimal("126.9538530"));
        assertThat(row.getAddr2()).isNull();
        assertThat(row.getFirstImage()).isNull();
        assertThat(row.getTel()).hasSize(100);
        assertThat(row.getModifiedAt()).isEqualTo(LocalDateTime.of(2026, 12, 14, 17, 46, 53));
        assertThat(TourInitialLoadService.modifiedAt("20261399000000")).isNull();
        assertThat(TourInitialLoadService.modifiedAt("2026")).isNull();
    }

    @Test
    void marksLogFailedAndRethrowsWhenTourApiFails() {
        when(tourApi.areaBasedList(14, 1, TourInitialLoadService.PAGE_SIZE))
                .thenThrow(new IllegalStateException("TourAPI 목록 요청 실패"));

        assertThatThrownBy(() -> service.load()).isInstanceOf(IllegalStateException.class);

        verify(syncLogDao).finish(eq(5L), eq("FAILED"), anyInt(), anyInt(), eq(0), startsWith("중단: TourAPI 목록 요청 실패"));
        verify(syncLogDao, never()).finish(anyLong(), eq("SUCCESS"), anyInt(), anyInt(), anyInt(), any());
    }

    /** DB 예외 메시지에는 SQL이 통째로 들어가 이력에 저장하지 못할 만큼 길 수 있습니다. */
    @Test
    void databaseErrorIsRecordedByItsKindOnly() {
        when(tourApi.areaBasedList(12, 1, TourInitialLoadService.PAGE_SIZE)).thenReturn(new TourApiPage(1,
                List.of(item("100", "11", "620", ""))));
        doThrow(new DataIntegrityViolationException("x".repeat(70_000))).when(tourSpotDao).upsertSpots(anyList());

        assertThatThrownBy(() -> service.load()).isInstanceOf(DataIntegrityViolationException.class);

        verify(syncLogDao).finish(5L, "FAILED", 0, 0, 0, "중단: DataIntegrityViolationException");
    }

    /** 덜 받은 것을 성공으로 적으면 다시 적재하지 않아 빠진 관광 정보가 채워지지 않습니다. */
    @Test
    void emptyPageBeforeTheEndIsAFailure() {
        when(tourApi.areaBasedList(12, 1, TourInitialLoadService.PAGE_SIZE)).thenReturn(new TourApiPage(3,
                List.of(item("100", "11", "620", ""), item("101", "11", "620", ""))));

        assertThatThrownBy(() -> service.load()).isInstanceOf(IllegalStateException.class);
        verify(syncLogDao).finish(eq(5L), eq("FAILED"), eq(2), eq(0), eq(0), startsWith("중단: "));

        // 받는 사이 원본이 줄어 정말 끝난 것이면 성공입니다.
        when(tourApi.areaBasedList(12, 2, TourInitialLoadService.PAGE_SIZE)).thenReturn(new TourApiPage(2, List.of()));
        assertThat(service.load().getInserted()).isEqualTo(2);
    }

    @Test
    void skipsWhenInitialLoadAlreadySucceeded() {
        when(syncLogDao.existsSuccess("INITIAL")).thenReturn(true);

        assertThat(service.loadIfNotDone()).isEmpty();

        verify(tourApi, never()).areaBasedList(anyInt(), anyInt(), anyInt());
        verify(syncLogDao, never()).insertRunning(any(TourSyncLogStart.class));
    }

    @Test
    void refusesToStartWithoutKey() {
        when(tourApi.isConfigured()).thenReturn(false);

        assertThatThrownBy(() -> service.load()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("TOUR_API_KEY");

        verify(syncLogDao, never()).insertRunning(any());
        verify(syncLogDao, never()).finish(anyLong(), anyString(), anyInt(), anyInt(), anyInt(), isNull());
    }

    private static TourApiItem item(String contentId, String regn, String signgu, String addr1) {
        return TourApiItem.builder().contentId(contentId).contentTypeId("12").title("관광지 " + contentId)
                .addr1(addr1).addr2("").mapx("").mapy("").firstImage("").tel("").modifiedTime("20261214174653")
                .lDongRegnCd(regn).lDongSignguCd(signgu).build();
    }

    private static RegionRow region(String code, String sidoCode, String sidoName, String sigunguName, int level) {
        RegionRow row = new RegionRow();
        ReflectionTestUtils.setField(row, "regionCode", code);
        ReflectionTestUtils.setField(row, "sidoCode", sidoCode);
        ReflectionTestUtils.setField(row, "sidoName", sidoName);
        ReflectionTestUtils.setField(row, "sigunguName", sigunguName);
        ReflectionTestUtils.setField(row, "level", level);
        return row;
    }
}
