package com.masil.content.service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.masil.content.client.TourApiClient;
import com.masil.content.dao.RegionDao;
import com.masil.content.dao.TourSpotDao;
import com.masil.content.dao.TourSyncLogDao;
import com.masil.content.dto.TourApiItem;
import com.masil.content.dto.TourApiPage;
import com.masil.content.dto.TourSpotSyncState;
import com.masil.content.dto.TourSpotUpsert;
import com.masil.content.dto.TourSyncLogStart;
import com.masil.content.dto.TourSyncResult;
import com.masil.content.support.RegionResolver;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * TourAPI에서 바뀐 관광 정보만 tour_spots에 반영합니다(F1001-B).
 * 마지막으로 성공한 날짜의 전날부터 오늘까지 하루씩 받으므로, 서버가 꺼져 있었거나 실패한 날의 변경분도 다음 실행에서 반영합니다.
 * TourAPI는 당일 변경분을 바로 공개하지 않으므로 이미 받은 이틀을 다시 받고, 이미 반영한 항목은 건너뜁니다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TourSyncService {
    public static final String SCHEDULED = "SCHEDULED";
    public static final String MANUAL = "MANUAL";
    /** TourAPI의 수정일과 03:00 실행 시각은 한국 시간 기준입니다. */
    public static final String ZONE = "Asia/Seoul";
    static final int PAGE_SIZE = 1000;
    /** 마지막으로 성공한 날짜에서 더 거슬러 올라가 다시 받는 일수입니다. */
    private static final int OVERLAP_DAYS = 1;
    private static final DateTimeFormatter DATE = DateTimeFormatter.BASIC_ISO_DATE;

    private final TourApiClient tourApi;
    private final RegionDao regionDao;
    private final TourSpotDao tourSpotDao;
    private final TourSyncLogDao syncLogDao;
    /** 정기 실행과 수동 실행이 겹치지 않게 합니다. 서버 한 대를 기준으로 합니다. */
    private final AtomicBoolean running = new AtomicBoolean();

    /**
     * 변경분 동기화를 실행하고 이력을 tour_sync_logs에 남깁니다.
     * API 키가 없거나, 최초 적재를 하지 않았거나, 이미 실행 중이면 아무것도 하지 않고 빈 값을 돌려줍니다.
     * 도중에 실패하면 이력을 FAILED로 남기고 예외를 다시 던집니다. 그때까지 받은 페이지는 저장되어 있습니다.
     *
     * @param syncType {@link #SCHEDULED} 또는 {@link #MANUAL}
     */
    public Optional<TourSyncResult> sync(String syncType) {
        return sync(syncType, LocalDate.now(ZoneId.of(ZONE)));
    }

    Optional<TourSyncResult> sync(String syncType, LocalDate today) {
        if (!tourApi.isConfigured()) {
            log.warn("TourAPI sync skipped: TOUR_API_KEY is not set.");
            return Optional.empty();
        }
        if (!running.compareAndSet(false, true)) {
            log.warn("TourAPI sync skipped: another sync is running.");
            return Optional.empty();
        }
        try {
            if (!syncLogDao.existsSuccess(TourInitialLoadService.SYNC_TYPE)) {
                log.warn("TourAPI sync skipped: the initial load has not succeeded yet.");
                return Optional.empty();
            }
            LocalDate from = syncLogDao.findLastSyncedDate().map(date -> LocalDate.parse(date, DATE)).orElse(today)
                    .minusDays(OVERLAP_DAYS);
            return Optional.of(run(syncType, from, today));
        } finally {
            running.set(false);
        }
    }

    private TourSyncResult run(String syncType, LocalDate from, LocalDate today) {
        RegionResolver regions = new RegionResolver(regionDao.findAll());
        TourSyncLogStart start = new TourSyncLogStart(syncType, today.format(DATE));
        syncLogDao.insertRunning(start);
        Counts counts = new Counts();
        try {
            for (LocalDate date = from; !date.isAfter(today); date = date.plusDays(1)) {
                syncDate(date.format(DATE), true, regions, counts);
                syncDate(date.format(DATE), false, regions, counts);
            }
        } catch (RuntimeException ex) {
            // DB 예외 메시지에는 SQL이 길게 들어가므로 종류만 남깁니다.
            String reason = ex instanceof IllegalStateException ? ex.getMessage() : ex.getClass().getSimpleName();
            finish(start, "FAILED", counts, "중단: " + reason);
            throw ex;
        }
        finish(start, "SUCCESS", counts, null);
        log.info("TourAPI sync finished ({} ~ {}): inserted {}, updated {}, hidden {}, skipped {}", from, today,
                counts.inserted, counts.updated, counts.hidden, counts.skipped);
        return new TourSyncResult(counts.inserted, counts.updated, counts.hidden, counts.skipped);
    }

    private void syncDate(String date, boolean visible, RegionResolver regions, Counts counts) {
        int received = 0;
        int total = 0;
        for (int pageNo = 1; ; pageNo++) {
            TourApiPage page = tourApi.syncList(date, visible, pageNo, PAGE_SIZE);
            // 빈 페이지는 전체 건수도 0으로 올 수 있어, 그때는 앞 페이지에서 받은 건수와 비교합니다.
            total = page.getTotalCount() > 0 ? page.getTotalCount() : total;
            if (page.getItems().isEmpty()) {
                if (received < total) {
                    requireShrunk(date, visible, received, total);
                }
                return;
            }
            save(page.getItems(), regions, counts);
            received += page.getItems().size();
            if (received >= total) {
                return;
            }
        }
    }

    /**
     * 앞에서 들은 건수보다 적게 받고 끝났습니다. 받는 사이 원본이 다시 수정돼 그날 목록에서 빠지면 정상이므로, 첫 페이지를 다시 물어
     * 지금 건수를 다 받았는지 봅니다. 아니면 일부만 받은 것이라 실패로 남기고 다음 실행에서 그날부터 다시 받습니다.
     */
    private void requireShrunk(String date, boolean visible, int received, int total) {
        int now = received == 0 ? total : tourApi.syncList(date, visible, 1, PAGE_SIZE).getTotalCount();
        if (now == 0 || now > received) {
            throw new IllegalStateException("TourAPI가 %s(%s) 변경분 %d건 중 %d건만 보냈습니다."
                    .formatted(date, visible ? "표출" : "비표출", Math.max(now, total), received));
        }
    }

    private void save(List<TourApiItem> items, RegionResolver regions, Counts counts) {
        // 같은 페이지에 같은 contentId가 두 번 오면 뒤의 것을 씁니다.
        Map<String, TourApiItem> received = new LinkedHashMap<>();
        items.stream().filter(item -> !item.getContentId().isEmpty())
                .forEach(item -> received.put(item.getContentId(), item));
        if (received.isEmpty()) {
            return;
        }
        Map<String, TourSpotSyncState> saved = tourSpotDao.findSyncStates(new ArrayList<>(received.keySet())).stream()
                .collect(Collectors.toMap(TourSpotSyncState::getContentId, Function.identity()));

        List<String> hidden = new ArrayList<>();
        List<TourSpotUpsert> changed = new ArrayList<>();
        for (TourApiItem item : received.values()) {
            TourSpotSyncState state = saved.get(item.getContentId());
            if ("0".equals(item.getShowFlag())) {
                if (state != null && state.isShowFlag()) {
                    hidden.add(item.getContentId());
                }
                continue;
            }
            if (!TourInitialLoadService.isSupportedType(item.getContentTypeId()) || isApplied(item, state)) {
                continue;
            }
            TourSpotUpsert row = TourInitialLoadService.toRow(item, Integer.parseInt(item.getContentTypeId()), regions);
            if (row == null) {
                counts.skipped++;
                continue;
            }
            changed.add(row);
        }
        if (!hidden.isEmpty()) {
            counts.hidden += tourSpotDao.hideSpots(hidden);
        }
        if (!changed.isEmpty()) {
            tourSpotDao.upsertSpots(changed);
            int updated = (int) changed.stream().filter(row -> saved.containsKey(row.getContentId())).count();
            counts.updated += updated;
            counts.inserted += changed.size() - updated;
        }
    }

    /** 표출 중이고 원본 수정시각이 같으면 이미 반영한 항목입니다. */
    private static boolean isApplied(TourApiItem item, TourSpotSyncState state) {
        return state != null && state.isShowFlag() && item.getModifiedTime().equals(state.getModifiedTime());
    }

    private void finish(TourSyncLogStart start, String status, Counts counts, String message) {
        String skipped = counts.skipped == 0 ? null : "지역을 식별할 수 없어 제외: " + counts.skipped + "건";
        String note = message == null ? skipped : skipped == null ? message : message + " " + skipped;
        syncLogDao.finish(start.getSyncId(), status, counts.inserted, counts.updated, counts.hidden, note);
    }

    private static final class Counts {
        private int inserted;
        private int updated;
        private int hidden;
        private int skipped;
    }
}
