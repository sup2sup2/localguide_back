package com.masil.content.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.masil.content.dao.RegionDao;
import com.masil.content.dao.TasteDao;
import com.masil.content.domain.TasteLevel;
import com.masil.content.dto.SavedPlace;
import com.masil.content.dto.SpotTaste;
import com.masil.content.dto.TasteSpot;
import com.masil.content.dto.TourSpotDetail;
import com.masil.content.support.PlaceFeatures;
import com.masil.content.support.RegionResolver;

import lombok.RequiredArgsConstructor;

/** 회원이 코스에 담은 장소와 좋아요를 누른 추천 글을 보고, 관광지가 취향에 맞는지 계산합니다. AI는 쓰지 않습니다. */
@Service
@RequiredArgsConstructor
public class SpotTasteService {
    /** 이보다 적으면 취향을 말하기 어렵습니다. */
    static final int MIN_PLACES = 3;
    /** 최근 기록부터 코스 장소와 추천 글을 각각 이만큼 봅니다. */
    private static final int MAX_PLACES = 100;

    private static final double GOOD_SHARE = 0.3;
    private static final int GOOD_COUNT = 2;
    /** 자주 가는 지역이면 특징이 조금 덜 겹쳐도 잘 맞는 곳으로 봅니다. */
    private static final double GOOD_SHARE_IN_REGION = 0.2;
    private static final int GOOD_COUNT_IN_REGION = 3;
    private static final double SIMILAR_SHARE = 0.1;
    private static final double REGION_SHARE = 0.3;

    private final TasteDao tasteDao;
    private final RegionDao regionDao;

    /** 회원이 담거나 좋아한 장소 하나입니다. contentId는 관광지와 맞추지 못했으면 null입니다. */
    private record Place(String key, String contentId, String sidoCode, Set<String> features) {
    }

    /** @param overview 관광지의 설명입니다. 없으면 null입니다. */
    public SpotTaste find(long userId, TourSpotDetail spot, String overview) {
        List<Place> places = places(userId);
        Set<String> spotFeatures = PlaceFeatures.find(spot.getTitle(), overview, spot.getContentTypeId());
        String sidoCode = sido(spot.getRegionCode());

        // 특징을 알 수 없는 장소는 비율에서 뺍니다. 넣으면 모르는 장소가 많은 회원에게 모두 맞지 않는 곳으로 나옵니다.
        long known = places.stream().filter(place -> !place.features().isEmpty()).count();
        Map<String, Integer> counts = new LinkedHashMap<>();
        places.forEach(place -> place.features().forEach(feature -> counts.merge(feature, 1, Integer::sum)));
        int inRegion = (int) places.stream().filter(place -> Objects.equals(place.sidoCode(), sidoCode)).count();
        boolean saved = places.stream().anyMatch(place -> spot.getContentId().equals(place.contentId()));

        SpotTaste.Count shared = most(counts, spotFeatures);
        return SpotTaste.builder()
                .level(level(places.size(), known, saved, spotFeatures, shared, inRegion))
                .placeCount(places.size())
                .saved(saved)
                .feature(spotFeatures.stream().findFirst().orElse(null))
                .shared(shared)
                .usual(most(counts, counts.keySet()))
                .region(inRegion == 0 ? null : new SpotTaste.Count(sidoName(spot.getRegionName()), inRegion))
                .build();
    }

    private static TasteLevel level(int total, long known, boolean saved, Set<String> spotFeatures,
                                    SpotTaste.Count shared, int inRegion) {
        if (saved) {
            return TasteLevel.GOOD;
        }
        if (total < MIN_PLACES) {
            return TasteLevel.UNKNOWN;
        }
        boolean oftenInRegion = inRegion >= 2 && (double) inRegion / total >= REGION_SHARE;
        boolean comparable = known >= MIN_PLACES && !spotFeatures.isEmpty();
        int count = comparable && shared != null ? shared.getCount() : 0;
        double share = count == 0 ? 0 : (double) count / known;
        if (share >= GOOD_SHARE && count >= GOOD_COUNT
                || oftenInRegion && share >= GOOD_SHARE_IN_REGION && count >= GOOD_COUNT_IN_REGION) {
            return TasteLevel.GOOD;
        }
        if (share >= SIMILAR_SHARE || oftenInRegion) {
            return TasteLevel.SIMILAR;
        }
        return comparable ? TasteLevel.DIFFERENT : TasteLevel.UNKNOWN;
    }

    /** names 중 가장 많은 것입니다. 수가 같으면 names에서 앞선 것입니다. */
    private static SpotTaste.Count most(Map<String, Integer> counts, Collection<String> names) {
        SpotTaste.Count most = null;
        for (String name : names) {
            int count = counts.getOrDefault(name, 0);
            if (count > (most == null ? 0 : most.getCount())) {
                most = new SpotTaste.Count(name, count);
            }
        }
        return most;
    }

    /** 같은 장소를 여러 코스에 담았거나 여러 글에서 좋아했어도 한 번만 셉니다. */
    private List<Place> places(long userId) {
        List<SavedPlace> saved = new ArrayList<>(tasteDao.findLikedPlaces(userId, MAX_PLACES));
        saved.addAll(tasteDao.findCoursePlaces(userId, MAX_PLACES));
        if (saved.isEmpty()) {
            return List.of();
        }
        RegionResolver regions = new RegionResolver(regionDao.findAll());
        Map<SavedPlace, TasteSpot> spots = match(saved, regions);
        Map<String, Place> places = new LinkedHashMap<>();
        for (SavedPlace place : saved) {
            Place read = read(place, spots.get(place), regions);
            places.putIfAbsent(read.key(), read);
        }
        return List.copyOf(places.values());
    }

    private static Place read(SavedPlace place, TasteSpot spot, RegionResolver regions) {
        Set<String> features = new LinkedHashSet<>(PlaceFeatures.find(place.getName(), place.getText(),
                place.getContentTypeId()));
        String regionCode = regionCode(place, regions);
        if (spot != null) {
            features.addAll(PlaceFeatures.find(spot.getTitle(), spot.getOverview(), spot.getContentTypeId()));
            regionCode = spot.getRegionCode();
        }
        String key = spot != null ? "TOUR_API:" + spot.getContentId()
                : place.getExternalPlaceId() != null ? place.getSourceType() + ":" + place.getExternalPlaceId()
                : "NAME:" + place.getName();
        return new Place(key, spot == null ? null : spot.getContentId(), sido(regionCode), features);
    }

    /** 코스 장소는 대부분 TMAP에서 골라 유형을 모릅니다. 같은 관광지를 찾아 유형과 설명을 빌려 옵니다. */
    private Map<SavedPlace, TasteSpot> match(List<SavedPlace> saved, RegionResolver regions) {
        Set<String> contentIds = new HashSet<>();
        Set<String> regionCodes = new HashSet<>();
        List<SavedPlace> byName = new ArrayList<>();
        for (SavedPlace place : saved) {
            if ("TOUR_API".equals(place.getSourceType())) {
                contentIds.add(place.getExternalPlaceId());
                continue;
            }
            String regionCode = regionCode(place, regions);
            if (place.getLat() != null && place.getLng() != null && regionCode != null
                    && compact(place.getName()).length() >= 2) {
                regionCodes.add(regionCode);
                byName.add(place);
            }
        }
        Map<String, TasteSpot> byContentId = contentIds.isEmpty() ? Map.of()
                : tasteDao.findByContentIds(contentIds).stream()
                        .collect(Collectors.toMap(TasteSpot::getContentId, Function.identity()));
        List<TasteSpot> named = byName.isEmpty() ? List.of() : tasteDao.findByNameAndPlace(regionCodes, byName);

        // SavedPlace에는 equals가 없으므로 행마다 따로 담깁니다.
        Map<SavedPlace, TasteSpot> matched = new HashMap<>();
        saved.stream().filter(place -> "TOUR_API".equals(place.getSourceType()))
                .forEach(place -> matched.put(place, byContentId.get(place.getExternalPlaceId())));
        byName.forEach(place -> matched.put(place, sameSpot(place, named)));
        return matched;
    }

    /**
     * "첨성대"와 "경주 첨성대", "조계사"와 "조계사(서울)"은 같은 곳으로 봅니다.
     * "장릉식당"처럼 이름 뒤에 다른 말이 붙은 곳은 다른 장소입니다.
     */
    private static TasteSpot sameSpot(SavedPlace place, List<TasteSpot> spots) {
        String name = compact(place.getName());
        return spots.stream().filter(spot -> compact(spot.getTitle()).endsWith(name) && near(place, spot))
                .min(Comparator.comparingInt((TasteSpot spot) -> compact(spot.getTitle()).length())
                        .thenComparingDouble(spot -> distance(place, spot)))
                .orElse(null);
    }

    /** 여러 장소를 한 번에 찾아오므로, 이름만 같은 다른 지역의 관광지를 여기서 거릅니다. */
    private static boolean near(SavedPlace place, TasteSpot spot) {
        return distance(place, spot) < 0.022;
    }

    private static double distance(SavedPlace place, TasteSpot spot) {
        return Math.hypot(minus(place.getLat(), spot.getMapy()), minus(place.getLng(), spot.getMapx()));
    }

    private static double minus(BigDecimal a, BigDecimal b) {
        return a.subtract(b).doubleValue();
    }

    private static String compact(String name) {
        return name == null ? "" : name.replaceAll("\\([^)]*\\)|\\[[^]]*]|\\s", "");
    }

    private static String regionCode(SavedPlace place, RegionResolver regions) {
        return place.getRegionCode() != null ? place.getRegionCode() : regions.resolve(null, null, place.getAddress());
    }

    private static String sido(String regionCode) {
        return regionCode == null || regionCode.length() < 2 ? null : regionCode.substring(0, 2);
    }

    /** "서울특별시 종로구"에서 시/도만 꺼냅니다. */
    private static String sidoName(String regionName) {
        return regionName.split(" ")[0];
    }
}
