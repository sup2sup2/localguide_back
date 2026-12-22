package com.masil.content.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.masil.content.client.TourApiClient;
import com.masil.content.dao.RegionDao;
import com.masil.content.dao.TourSpotDao;
import com.masil.content.dao.TourSyncLogDao;
import com.masil.content.dto.TourApiItem;
import com.masil.content.dto.TourApiPage;
import com.masil.content.dto.TourLoadResult;
import com.masil.content.dto.TourSpotUpsert;
import com.masil.content.dto.TourSyncLogStart;
import com.masil.content.support.RegionResolver;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * TourAPI 전국 8종 관광 정보를 tour_spots에 처음 한 번 적재합니다(F1001-A).
 * 유형별로 1,000건씩 받아 content_id 기준으로 넣거나 갱신하고, 실행 이력을 tour_sync_logs에 INITIAL로 남깁니다.
 * 페이지마다 바로 저장하므로 중간에 실패해도 받은 만큼은 남고, 다시 실행하면 같은 항목은 갱신됩니다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TourInitialLoadService {
    public static final String SYNC_TYPE = "INITIAL";
    /** 관광지, 문화시설, 축제공연행사, 여행코스, 레포츠, 숙박, 쇼핑, 음식점 */
    static final List<Integer> CONTENT_TYPES = List.of(12, 14, 15, 25, 28, 32, 38, 39);
    static final int PAGE_SIZE = 1000;
    private static final DateTimeFormatter MODIFIED_TIME =
            DateTimeFormatter.ofPattern("uuuuMMddHHmmss").withResolverStyle(ResolverStyle.STRICT);

    private final TourApiClient tourApi;
    private final RegionDao regionDao;
    private final TourSpotDao tourSpotDao;
    private final TourSyncLogDao syncLogDao;

    /** 성공한 최초 적재 이력이 있으면 아무것도 하지 않고 빈 값을 돌려줍니다. */
    public Optional<TourLoadResult> loadIfNotDone() {
        if (syncLogDao.existsSuccess(SYNC_TYPE)) {
            log.info("TourAPI initial load already succeeded; skipping.");
            return Optional.empty();
        }
        return Optional.of(load());
    }

    /** 전체 적재를 실행합니다. 실패하면 이력을 FAILED로 남기고 예외를 다시 던집니다. */
    public TourLoadResult load() {
        if (!tourApi.isConfigured()) {
            throw new IllegalStateException("TOUR_API_KEY가 설정되지 않아 TourAPI 최초 적재를 할 수 없습니다.");
        }
        RegionResolver regions = new RegionResolver(regionDao.findAll());
        TourSyncLogStart start = new TourSyncLogStart(SYNC_TYPE, null);
        syncLogDao.insertRunning(start);
        Counts counts = new Counts();
        try {
            for (int contentTypeId : CONTENT_TYPES) {
                loadType(contentTypeId, regions, counts);
            }
        } catch (RuntimeException ex) {
            // DB 예외 메시지에는 SQL이 길게 들어가 이력을 저장하지 못할 수 있으므로 종류만 남깁니다.
            String reason = ex instanceof IllegalStateException ? ex.getMessage() : ex.getClass().getSimpleName();
            syncLogDao.finish(start.getSyncId(), "FAILED", counts.inserted, counts.updated, 0,
                    "중단: " + reason + skippedNote(counts));
            throw ex;
        }
        String note = counts.skipped == 0 ? null : skippedNote(counts).strip();
        syncLogDao.finish(start.getSyncId(), "SUCCESS", counts.inserted, counts.updated, 0, note);
        log.info("TourAPI initial load finished: inserted {}, updated {}, skipped {}", counts.inserted,
                counts.updated, counts.skipped);
        return new TourLoadResult(counts.inserted, counts.updated, counts.skipped);
    }

    private void loadType(int contentTypeId, RegionResolver regions, Counts counts) {
        int pageNo = 1;
        int received = 0;
        int total = 0;
        while (true) {
            TourApiPage page = tourApi.areaBasedList(contentTypeId, pageNo, PAGE_SIZE);
            // 빈 페이지는 전체 건수도 0으로 올 수 있어, 그때는 앞 페이지에서 받은 건수와 비교합니다.
            total = page.getTotalCount() > 0 ? page.getTotalCount() : total;
            if (page.getItems().isEmpty()) {
                if (received < total) {
                    throw new IllegalStateException("TourAPI가 유형 %d의 %d건 중 %d건만 보냈습니다."
                            .formatted(contentTypeId, total, received));
                }
                break;
            }
            save(page.getItems(), contentTypeId, regions, counts);
            received += page.getItems().size();
            if (received >= total) {
                break;
            }
            pageNo++;
        }
        log.info("TourAPI initial load: content type {} received {}", contentTypeId, received);
    }

    private void save(List<TourApiItem> items, int contentTypeId, RegionResolver regions, Counts counts) {
        // 같은 페이지에 같은 contentId가 두 번 오면 뒤의 것을 씁니다.
        Map<String, TourSpotUpsert> rows = new LinkedHashMap<>();
        for (TourApiItem item : items) {
            TourSpotUpsert row = toRow(item, contentTypeId, regions);
            if (row == null) {
                counts.skipped++;
            } else {
                rows.put(row.getContentId(), row);
            }
        }
        if (rows.isEmpty()) {
            return;
        }
        Set<String> existing = Set.copyOf(tourSpotDao.findExistingContentIds(new ArrayList<>(rows.keySet())));
        tourSpotDao.upsertSpots(new ArrayList<>(rows.values()));
        counts.updated += existing.size();
        counts.inserted += rows.size() - existing.size();
    }

    /** 저장할 수 없는 항목(contentId 없음, 지역 식별 불가)은 null입니다. */
    static TourSpotUpsert toRow(TourApiItem item, int requestedType, RegionResolver regions) {
        if (item.getContentId().isEmpty() || item.getContentId().length() > 20 || item.getTitle().isEmpty()) {
            return null;
        }
        String regionCode = regions.resolve(item.getLDongRegnCd(), item.getLDongSignguCd(), item.getAddr1());
        if (regionCode == null) {
            return null;
        }
        return TourSpotUpsert.builder()
                .contentId(item.getContentId())
                .contentTypeId(parseType(item.getContentTypeId(), requestedType))
                .regionCode(regionCode)
                .title(cut(item.getTitle(), 200))
                .addr1(cut(item.getAddr1(), 255))
                .addr2(cut(item.getAddr2(), 255))
                .mapx(coordinate(item.getMapx(), 4))
                .mapy(coordinate(item.getMapy(), 3))
                .firstImage(cut(item.getFirstImage(), 500))
                .tel(cut(item.getTel(), 100))
                .modifiedTime(item.getModifiedTime().length() == 14 ? item.getModifiedTime() : null)
                .modifiedAt(modifiedAt(item.getModifiedTime()))
                .build();
    }

    /** TourAPI 원본 수정시각(yyyyMMddHHmmss)을 변환합니다. 없거나 형식이 다르면 null입니다. */
    static LocalDateTime modifiedAt(String modifiedTime) {
        if (modifiedTime == null || modifiedTime.length() != 14) {
            return null;
        }
        try {
            return LocalDateTime.parse(modifiedTime, MODIFIED_TIME);
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    static boolean isSupportedType(String contentTypeId) {
        return CONTENT_TYPES.stream().anyMatch(type -> String.valueOf(type).equals(contentTypeId));
    }

    private static int parseType(String value, int requestedType) {
        try {
            int type = Integer.parseInt(value);
            return CONTENT_TYPES.contains(type) ? type : requestedType;
        } catch (NumberFormatException ex) {
            return requestedType;
        }
    }

    /** 경도(mapx, DECIMAL(11,7))는 정수부 4자리, 위도(mapy, DECIMAL(10,7))는 3자리까지입니다. 넘거나 숫자가 아니면 null입니다. */
    private static BigDecimal coordinate(String value, int integerDigits) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            BigDecimal number = new BigDecimal(value).setScale(7, RoundingMode.HALF_UP);
            return number.abs().compareTo(BigDecimal.TEN.pow(integerDigits)) < 0 ? number : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String cut(String value, int max) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        return value.codePointCount(0, value.length()) <= max ? value
                : value.substring(0, value.offsetByCodePoints(0, max));
    }

    private static String skippedNote(Counts counts) {
        return counts.skipped == 0 ? "" : " 지역을 식별할 수 없어 제외: " + counts.skipped + "건";
    }

    private static final class Counts {
        private int inserted;
        private int updated;
        private int skipped;
    }
}
