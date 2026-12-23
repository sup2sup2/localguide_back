package com.masil.content.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import com.masil.content.client.TourApiClient;
import com.masil.content.dao.TourSpotDao;
import com.masil.content.dto.NearbySpot;
import com.masil.content.dto.TourApiDetail;
import com.masil.content.dto.TourSpotCache;
import com.masil.content.dto.TourSpotDetail;
import com.masil.content.dto.TourSpotDetailResponse;
import com.masil.content.dto.TourSpotUsage;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Slf4j
@Service
@RequiredArgsConstructor
public class TourSpotService {
    /** 관광지, 문화시설, 레포츠 */
    private static final List<Integer> SIGHT_TYPES = List.of(12, 14, 28);
    private static final List<Integer> FOOD_TYPES = List.of(39);
    private static final int NEARBY_SIZE = 4;

    private final TourSpotDao tourSpotDao;
    private final TourApiClient tourApiClient;
    private final JsonMapper json = JsonMapper.builder().build();
    /** TourAPI에서 받고 있는 관광지입니다. 끝나면 지웁니다. */
    private final Map<Long, CompletableFuture<TourSpotDetailResponse>> loading = new ConcurrentHashMap<>();

    /** 관광지 상세에 근처 관광지와 맛집을 붙입니다. */
    public TourSpotDetailResponse getDetail(long spotId) {
        TourSpotDetailResponse spot = getSpot(spotId);
        return spot.toBuilder().nearbySights(nearby(spot, SIGHT_TYPES)).nearbyFoods(nearby(spot, FOOD_TYPES)).build();
    }

    /**
     * 근처 장소를 뺀 관광지 상세입니다. 상세 설명·홈페이지, 이용 정보, 사진 중 아직 없는 것은 TourAPI에서 함께 가져와
     * tour_spots에 캐시합니다. 실패해도 상세는 응답하고, 받지 못한 값은 다음에 다시 가져옵니다.
     * 같은 관광지를 함께 연 요청은 먼저 온 요청이 받은 결과를 같이 씁니다.
     */
    TourSpotDetailResponse getSpot(long spotId) {
        TourSpotDetail spot = tourSpotDao.findVisibleDetail(spotId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLACE_NOT_FOUND));
        if (isComplete(spot)) {
            return load(spot, false);
        }
        var mine = new CompletableFuture<TourSpotDetailResponse>();
        var others = loading.putIfAbsent(spotId, mine);
        if (others != null) {
            // 먼저 온 요청이 예외로 끝나면 저장된 값만으로 답합니다.
            return others.exceptionally(ex -> load(spot, false)).join();
        }
        try {
            // 위에서 읽은 뒤에 앞선 요청이 저장하고 끝났을 수 있어 다시 읽습니다.
            TourSpotDetailResponse response = load(tourSpotDao.findVisibleDetail(spotId).orElse(spot), true);
            mine.complete(response);
            return response;
        } catch (RuntimeException | Error ex) {
            mine.completeExceptionally(ex);
            throw ex;
        } finally {
            loading.remove(spotId, mine);
        }
    }

    private boolean isComplete(TourSpotDetail spot) {
        return spot.getOverview() != null && spot.getHomepage() != null
                && read(spot, spot.getUsageInfo(), new TypeReference<TourSpotUsage>() { }) != null
                && read(spot, spot.getPhotos(), new TypeReference<List<String>>() { }) != null;
    }

    /** ask가 true면 저장하지 않은 값을 TourAPI에서 받아 저장합니다. */
    private TourSpotDetailResponse load(TourSpotDetail spot, boolean ask) {
        TourSpotUsage usage = read(spot, spot.getUsageInfo(), new TypeReference<>() { });
        List<String> photos = read(spot, spot.getPhotos(), new TypeReference<>() { });
        String contentId = spot.getContentId();
        TourApiDetail detail = null;
        TourSpotUsage newUsage = null;
        List<String> newPhotos = null;
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var detailCall = call(pool, ask && (spot.getOverview() == null || spot.getHomepage() == null),
                    () -> tourApiClient.detail(contentId));
            var usageCall = call(pool, ask && usage == null,
                    () -> tourApiClient.usage(contentId, spot.getContentTypeId()));
            var photosCall = call(pool, ask && photos == null, () -> tourApiClient.photos(contentId));
            detail = detailCall.join();
            newUsage = usageCall.join();
            newPhotos = photosCall.join();
        }
        if (detail != null || newUsage != null || newPhotos != null) {
            save(spot.getSpotId(), detail, newUsage, newPhotos);
        }
        String overview = spot.getOverview() == null && detail != null ? detail.getOverview() : spot.getOverview();
        String homepage = spot.getHomepage() == null && detail != null ? detail.getHomepage() : spot.getHomepage();
        return TourSpotDetailResponse.of(spot, overview, homepage).toBuilder()
                .usage(usage == null ? newUsage : usage)
                .photos(allPhotos(spot.getFirstImage(), photos == null ? newPhotos : photos)).build();
    }

    private static <T> CompletableFuture<T> call(Executor pool, boolean needed,
                                                 Supplier<Optional<T>> request) {
        return needed ? CompletableFuture.supplyAsync(() -> request.get().orElse(null), pool)
                : CompletableFuture.completedFuture(null);
    }

    private void save(long spotId, TourApiDetail detail, TourSpotUsage usage, List<String> photos) {
        try {
            tourSpotDao.updateDetailIfEmpty(spotId, new TourSpotCache(
                    detail == null ? null : Objects.requireNonNullElse(detail.getOverview(), ""),
                    detail == null ? null : detail.getHomepage(),
                    usage == null ? null : json.writeValueAsString(usage),
                    photos == null ? null : json.writeValueAsString(photos)));
        } catch (DataAccessException ex) {
            log.warn("Tour detail cache failed for spot {} ({})", spotId, ex.getClass().getSimpleName());
        }
    }

    /** 아직 저장하지 않았거나 읽을 수 없으면 null입니다. */
    private <T> T read(TourSpotDetail spot, String saved, TypeReference<T> type) {
        if (saved == null) {
            return null;
        }
        try {
            return json.readValue(saved, type);
        } catch (JacksonException ex) {
            log.warn("Saved detail of spot {} cannot be read ({})", spot.getSpotId(), ex.getClass().getSimpleName());
            return null;
        }
    }

    /** 대표 사진을 맨 앞에 두고, 폴더만 다른 같은 사진은 한 번만 넣습니다. */
    private static List<String> allPhotos(String firstImage, List<String> photos) {
        List<String> urls = new ArrayList<>();
        if (firstImage != null && !firstImage.isBlank()) {
            urls.add(firstImage);
        }
        if (photos != null) {
            urls.addAll(photos);
        }
        Set<String> names = new HashSet<>();
        return urls.stream().filter(url -> names.add(url.substring(url.lastIndexOf('/') + 1).toLowerCase())).toList();
    }

    private List<NearbySpot> nearby(TourSpotDetailResponse spot, List<Integer> types) {
        BigDecimal mapx = spot.getMapx();
        BigDecimal mapy = spot.getMapy();
        // 위치를 모르는 곳은 0으로 들어 있습니다.
        if (mapx == null || mapy == null || mapx.signum() == 0 || mapy.signum() == 0) {
            return List.of();
        }
        return tourSpotDao.findNearby(Long.parseLong(spot.getSpotId()), mapx, mapy, types, NEARBY_SIZE);
    }
}
