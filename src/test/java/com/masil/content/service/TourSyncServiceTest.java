package com.masil.content.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.content.client.TourApiClient;
import com.masil.content.dao.RegionDao;
import com.masil.content.dao.TourSpotDao;
import com.masil.content.dao.TourSyncLogDao;
import com.masil.content.dto.RegionRow;
import com.masil.content.dto.TourApiItem;
import com.masil.content.dto.TourApiPage;
import com.masil.content.dto.TourSpotSyncState;
import com.masil.content.dto.TourSpotUpsert;
import com.masil.content.dto.TourSyncLogStart;

class TourSyncServiceTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 21);
    private static final int SIZE = TourSyncService.PAGE_SIZE;
    private TourApiClient tourApi;
    private TourSpotDao tourSpotDao;
    private TourSyncLogDao syncLogDao;
    private TourSyncService service;

    @BeforeEach
    void setUp() {
        tourApi = mock(TourApiClient.class);
        RegionDao regionDao = mock(RegionDao.class);
        tourSpotDao = mock(TourSpotDao.class);
        syncLogDao = mock(TourSyncLogDao.class);
        service = new TourSyncService(tourApi, regionDao, tourSpotDao, syncLogDao);

        when(tourApi.isConfigured()).thenReturn(true);
        when(syncLogDao.existsSuccess("INITIAL")).thenReturn(true);
        when(syncLogDao.findLastSyncedDate()).thenReturn(Optional.of("20261221"));
        RegionRow seoul = new RegionRow();
        ReflectionTestUtils.setField(seoul, "regionCode", "11");
        ReflectionTestUtils.setField(seoul, "sidoCode", "11");
        ReflectionTestUtils.setField(seoul, "sidoName", "서울특별시");
        ReflectionTestUtils.setField(seoul, "level", 1);
        when(regionDao.findAll()).thenReturn(List.of(seoul));
        when(tourApi.syncList(anyString(), anyBoolean(), anyInt(), anyInt())).thenReturn(new TourApiPage(0, List.of()));
        doAnswer(invocation -> {
            TourSyncLogStart start = invocation.getArgument(0);
            ReflectionTestUtils.setField(start, "syncId", 7L);
            return null;
        }).when(syncLogDao).insertRunning(any());
    }

    @Test
    void savesOnlyNewAndChangedItemsAndHidesRemovedOnes() {
        when(tourApi.syncList("20261221", true, 1, SIZE)).thenReturn(new TourApiPage(7, List.of(
                item("new", "12", "11", "1"), item("changed", "12", "11", "1"), item("same", "12", "11", "1"),
                item("shownAgain", "12", "11", "1"), item("noRegion", "12", "", "1"))));
        when(tourApi.syncList("20261221", true, 2, SIZE)).thenReturn(new TourApiPage(7, List.of(
                item("otherType", "99", "11", "1"), item("noType", "", "11", "1"))));
        when(tourApi.syncList("20261221", false, 1, SIZE)).thenReturn(new TourApiPage(3, List.of(
                item("removed", "12", "11", "0"), item("alreadyHidden", "12", "11", "0"),
                item("neverSaved", "12", "11", "0"))));
        List<TourSpotSyncState> saved = List.of(state("changed", "20261201000000", true),
                state("same", "20261221010000", true), state("shownAgain", "20261221010000", false),
                state("removed", "20261201000000", true), state("alreadyHidden", "20261201000000", false));
        when(tourSpotDao.findSyncStates(anyList())).thenAnswer(invocation -> saved.stream()
                .filter(row -> invocation.<List<String>>getArgument(0).contains(row.getContentId())).toList());
        when(tourSpotDao.hideSpots(List.of("removed"))).thenReturn(1);

        var result = service.sync(TourSyncService.SCHEDULED, TODAY).orElseThrow();

        assertThat(result.getInserted()).isEqualTo(1);
        assertThat(result.getUpdated()).isEqualTo(2);
        assertThat(result.getHidden()).isEqualTo(1);
        assertThat(result.getSkipped()).isEqualTo(1);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<TourSpotUpsert>> rows = ArgumentCaptor.forClass(List.class);
        verify(tourSpotDao).upsertSpots(rows.capture());
        assertThat(rows.getValue()).extracting(TourSpotUpsert::getContentId)
                .containsExactly("new", "changed", "shownAgain");
        verify(tourSpotDao).hideSpots(anyList());
        verify(syncLogDao).finish(7L, "SUCCESS", 1, 2, 1, "지역을 식별할 수 없어 제외: 1건");
    }

    @Test
    void catchesUpEveryDayFromTheDayBeforeTheLastSuccessThroughToday() {
        when(syncLogDao.findLastSyncedDate()).thenReturn(Optional.of("20261201"));

        service.sync(TourSyncService.MANUAL, LocalDate.of(2026, 12, 2));

        for (String date : List.of("20261130", "20261201", "20261202")) {
            verify(tourApi).syncList(date, true, 1, SIZE);
            verify(tourApi).syncList(date, false, 1, SIZE);
        }
        verify(tourApi, times(6)).syncList(anyString(), anyBoolean(), anyInt(), anyInt());
        ArgumentCaptor<TourSyncLogStart> start = ArgumentCaptor.forClass(TourSyncLogStart.class);
        verify(syncLogDao).insertRunning(start.capture());
        assertThat(start.getValue().getSyncType()).isEqualTo("MANUAL");
        assertThat(start.getValue().getTargetDate()).isEqualTo("20261202");
        verify(syncLogDao).finish(7L, "SUCCESS", 0, 0, 0, null);
    }

    @Test
    void recordsFailureAndCanRunAgain() {
        when(tourApi.syncList("20261221", false, 1, SIZE)).thenThrow(new IllegalStateException("TourAPI 목록 요청 실패"))
                .thenThrow(new QueryTimeoutException("긴 SQL")).thenReturn(new TourApiPage(0, List.of()));

        assertThatThrownBy(() -> service.sync(TourSyncService.SCHEDULED, TODAY))
                .isInstanceOf(IllegalStateException.class);
        verify(syncLogDao).finish(7L, "FAILED", 0, 0, 0, "중단: TourAPI 목록 요청 실패");
        assertThatThrownBy(() -> service.sync(TourSyncService.SCHEDULED, TODAY))
                .isInstanceOf(QueryTimeoutException.class);
        verify(syncLogDao).finish(7L, "FAILED", 0, 0, 0, "중단: QueryTimeoutException");

        assertThat(service.sync(TourSyncService.SCHEDULED, TODAY)).isPresent();
    }

    /** 두 번째 페이지가 비어 오면 일부만 받은 것입니다. 빈 페이지의 전체 건수는 0으로 올 수도 있습니다. */
    @Test
    void anEmptyPageBeforeTheEndIsAFailure() {
        when(tourApi.syncList("20261221", true, 1, SIZE)).thenReturn(new TourApiPage(3, List.of(
                item("a", "12", "11", "1"), item("b", "12", "11", "1"))));
        for (int total : new int[] {0, 3}) {
            when(tourApi.syncList("20261221", true, 2, SIZE)).thenReturn(new TourApiPage(total, List.of()));
            assertThatThrownBy(() -> service.sync(TourSyncService.SCHEDULED, TODAY))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("3건 중 2건만");
        }
        when(tourApi.syncList("20261221", true, 1, SIZE)).thenReturn(new TourApiPage(3, List.of()));
        assertThatThrownBy(() -> service.sync(TourSyncService.SCHEDULED, TODAY))
                .hasMessageContaining("3건 중 0건만");
        verify(syncLogDao, times(3)).finish(eq(7L), eq("FAILED"), anyInt(), anyInt(), anyInt(), any());
        verify(syncLogDao, never()).finish(anyLong(), eq("SUCCESS"), anyInt(), anyInt(), anyInt(), any());
    }

    /** 받는 사이 원본이 다시 수정돼 그날 목록이 줄거나 늘어난 것은 실패가 아닙니다. */
    @Test
    void aListThatChangesWhileItIsReadIsNotAFailure() {
        when(tourApi.syncList("20261221", true, 1, SIZE))
                .thenReturn(new TourApiPage(3, List.of(item("a", "12", "11", "1"), item("b", "12", "11", "1"))))
                .thenReturn(new TourApiPage(2, List.of(item("a", "12", "11", "1"), item("b", "12", "11", "1"))));
        assertThat(service.sync(TourSyncService.SCHEDULED, TODAY)).isPresent();

        when(tourApi.syncList("20261221", false, 1, SIZE)).thenReturn(
                new TourApiPage(3, List.of(item("c", "12", "11", "0"), item("d", "12", "11", "0"))));
        when(tourApi.syncList("20261221", false, 2, SIZE)).thenReturn(new TourApiPage(2, List.of()));
        assertThat(service.sync(TourSyncService.SCHEDULED, TODAY)).isPresent();

        when(tourApi.syncList("20261221", false, 2, SIZE)).thenReturn(
                new TourApiPage(4, List.of(item("e", "12", "11", "0"))));
        when(tourApi.syncList("20261221", false, 3, SIZE)).thenReturn(
                new TourApiPage(4, List.of(item("f", "12", "11", "0"))));
        assertThat(service.sync(TourSyncService.SCHEDULED, TODAY)).isPresent();
        verify(syncLogDao, times(3)).finish(eq(7L), eq("SUCCESS"), anyInt(), anyInt(), anyInt(), any());
    }

    @Test
    void refusesToRunTwiceAtTheSameTime() {
        when(tourApi.syncList("20261221", true, 1, SIZE)).thenAnswer(invocation -> {
            assertThat(service.sync(TourSyncService.MANUAL, TODAY)).isEmpty();
            return new TourApiPage(0, List.of());
        });

        assertThat(service.sync(TourSyncService.SCHEDULED, TODAY)).isPresent();

        verify(syncLogDao).insertRunning(any());
    }

    @Test
    void doesNothingWithoutKeyOrInitialLoad() {
        when(syncLogDao.existsSuccess("INITIAL")).thenReturn(false);
        assertThat(service.sync(TourSyncService.SCHEDULED, TODAY)).isEmpty();
        when(tourApi.isConfigured()).thenReturn(false);
        assertThat(service.sync(TourSyncService.SCHEDULED, TODAY)).isEmpty();

        verify(tourApi, never()).syncList(anyString(), anyBoolean(), anyInt(), anyInt());
        verify(syncLogDao, never()).insertRunning(any());
        verify(syncLogDao, never()).finish(anyLong(), eq("FAILED"), anyInt(), anyInt(), anyInt(), any());
    }

    private static TourApiItem item(String contentId, String type, String regn, String showFlag) {
        return TourApiItem.builder().contentId(contentId).contentTypeId(type).title("관광지 " + contentId).addr1("")
                .addr2("").mapx("").mapy("").firstImage("").tel("").modifiedTime("20261221010000")
                .lDongRegnCd(regn).lDongSignguCd("").showFlag(showFlag).build();
    }

    private static TourSpotSyncState state(String contentId, String modifiedTime, boolean showFlag) {
        TourSpotSyncState state = new TourSpotSyncState();
        ReflectionTestUtils.setField(state, "contentId", contentId);
        ReflectionTestUtils.setField(state, "modifiedTime", modifiedTime);
        ReflectionTestUtils.setField(state, "showFlag", showFlag);
        return state;
    }
}
