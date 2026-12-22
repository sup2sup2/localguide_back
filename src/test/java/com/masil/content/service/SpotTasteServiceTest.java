package com.masil.content.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.content.dao.RegionDao;
import com.masil.content.dao.TasteDao;
import com.masil.content.domain.TasteLevel;
import com.masil.content.dto.RegionRow;
import com.masil.content.dto.SavedPlace;
import com.masil.content.dto.SpotTaste;
import com.masil.content.dto.TasteSpot;
import com.masil.content.dto.TourSpotDetail;

class SpotTasteServiceTest {
    private static final long USER = 1L;
    private final TasteDao dao = mock(TasteDao.class);
    private final RegionDao regions = mock(RegionDao.class);
    private final SpotTasteService service = new SpotTasteService(dao, regions);
    private final List<SavedPlace> course = new ArrayList<>();
    private final List<SavedPlace> liked = new ArrayList<>();
    private final List<TasteSpot> spots = new ArrayList<>();

    @BeforeEach
    void setUp() {
        when(regions.findAll()).thenReturn(List.of(region("11", "11", "서울특별시", null, 1),
                region("11110", "11", "서울특별시", "종로구", 2), region("26", "26", "부산광역시", null, 1),
                region("47", "47", "경상북도", null, 1), region("47130", "47", "경상북도", "경주시", 2)));
        when(dao.findCoursePlaces(eq(USER), anyInt())).thenReturn(course);
        when(dao.findLikedPlaces(eq(USER), anyInt())).thenReturn(liked);
        when(dao.findByNameAndPlace(any(), any())).thenReturn(spots);
        when(dao.findByContentIds(any())).thenReturn(spots);
    }

    @Test
    void aNewMemberGetsNoJudgement() {
        SpotTaste taste = find("해운대해수욕장", 12, "26");
        assertThat(taste.getLevel()).isEqualTo(TasteLevel.UNKNOWN);
        assertThat(taste.getPlaceCount()).isZero();
        assertThat(taste.getUsual()).isNull();
        assertThat(taste.getRegion()).isNull();
        verify(dao, never()).findByNameAndPlace(any(), any());

        stop("1", "경복궁", "서울 종로구");
        stop("2", "창덕궁", "서울 종로구");
        assertThat(find("덕수궁", 12, "11").getLevel()).isEqualTo(TasteLevel.UNKNOWN);
    }

    @Test
    void comparesFeaturesAndSaysWhy() {
        stop("1", "경복궁", "서울 종로구");
        stop("2", "창덕궁", "서울 종로구");
        stop("3", "통인시장", "서울 종로구");
        stop("4", "어떤 건물", "서울 종로구");

        SpotTaste good = find("국립경주박물관", 14, "47130");
        assertThat(good.getLevel()).isEqualTo(TasteLevel.GOOD);
        assertThat(good.getPlaceCount()).isEqualTo(4);
        assertThat(good.isSaved()).isFalse();
        assertCount(good.getShared(), "역사", 2);
        assertThat(good.getRegion()).isNull();

        SpotTaste different = find("해운대해수욕장", 12, "26");
        assertThat(different.getLevel()).isEqualTo(TasteLevel.DIFFERENT);
        assertThat(different.getFeature()).isEqualTo("바다");
        assertThat(different.getShared()).isNull();
        assertCount(different.getUsual(), "역사", 2);

        SpotTaste sameRegion = find("한강수영장", 28, "11");
        assertThat(sameRegion.getLevel()).isEqualTo(TasteLevel.SIMILAR);
        assertCount(sameRegion.getRegion(), "서울특별시", 4);
    }

    @Test
    void onePlaceInCommonIsOnlySimilar() {
        stop("1", "경복궁", "서울 종로구");
        stop("2", "해운대해수욕장", "부산 해운대구");
        stop("3", "통인시장", "서울 종로구");
        assertThat(find("국립경주박물관", 12, "47130").getLevel()).isEqualTo(TasteLevel.SIMILAR);
    }

    @Test
    void aFamiliarRegionNeedsAThirdPlaceInCommon() {
        for (int i = 0; i < 8; i++) {
            stop("m" + i, i + "미술관", "서울 종로구");
        }
        stop("p1", "가산사", "서울 종로구");
        stop("p2", "나산사", "서울 종로구");
        assertThat(find("다산사", 12, "11").getLevel()).isEqualTo(TasteLevel.SIMILAR);
        stop("p3", "라산사", "서울 종로구");
        assertThat(find("다산사", 12, "11").getLevel()).isEqualTo(TasteLevel.GOOD);
        assertThat(find("다산사", 12, "26").getLevel()).isEqualTo(TasteLevel.SIMILAR);
    }

    @Test
    void aSpotWithoutAnyFeatureCannotBeJudged() {
        stop("1", "경복궁", "서울 종로구");
        stop("2", "창덕궁", "서울 종로구");
        stop("3", "운현궁", "서울 종로구");
        SpotTaste taste = find("어떤 곳", 12, "26");
        assertThat(taste.getLevel()).isEqualTo(TasteLevel.UNKNOWN);
        assertThat(taste.getFeature()).isNull();
    }

    @Test
    void theSamePlaceCountsOnce() {
        stop("1", "경복궁", "서울 종로구");
        stop("1", "경복궁", "서울 종로구");
        stop("1", "경복궁", "서울 종로구");
        assertThat(find("덕수궁", 12, "11").getPlaceCount()).isEqualTo(1);
    }

    @Test
    void borrowsTheTypeOfTheSameTouristSpot() {
        stop("1", "산속의친구", "서울 종로구");
        stop("2", "장릉", "서울 종로구");
        stop("3", "어떤 건물", "서울 종로구");
        spot("100", "농가맛집 산속의친구", 39, "11110", "0");
        spot("101", "장릉식당", 39, "11110", "0");
        spot("102", "영월 장릉(단종)", 12, "11110", "0.005");
        spot("103", "멀리 있는 산속의친구", 28, "47130", "1");

        SpotTaste food = find("맛있는집", 39, "26");
        assertCount(food.getShared(), "맛집", 1);
        // 이름 뒤에 다른 말이 붙은 "장릉식당"이 아니라 능과 맞춥니다.
        assertThat(saved("102").isSaved()).isEqualTo(true);
        assertThat(saved("101").isSaved()).isEqualTo(false);
        assertThat(saved("102").getLevel()).isEqualTo(TasteLevel.GOOD);
    }

    @Test
    void readsLikedPostsAndTourismStops() {
        SavedPlace post = place(null, null, "부산 바다 산책", null);
        ReflectionTestUtils.setField(post, "text", "부산 바다 산책 바다를 따라 걸어요");
        ReflectionTestUtils.setField(post, "regionCode", "26");
        liked.add(post);
        course.add(place("TOUR_API", "100", "이름이 바뀐 곳", null));
        course.add(place("TOUR_API", "없는 곳", "광안리해변", null));
        spot("100", "다대포해변", 12, "26", "0");

        SpotTaste taste = find("해운대해수욕장", 12, "26");
        assertThat(taste.getLevel()).isEqualTo(TasteLevel.GOOD);
        assertCount(taste.getShared(), "바다", 3);
        assertCount(taste.getRegion(), "부산광역시", 2);
        verify(dao, never()).findByNameAndPlace(any(), any());
    }

    private SpotTaste saved(String contentId) {
        TourSpotDetail spot = detail("장릉", 12, "11110");
        ReflectionTestUtils.setField(spot, "contentId", contentId);
        return service.find(USER, spot, null);
    }

    private SpotTaste find(String title, int type, String regionCode) {
        return service.find(USER, detail(title, type, regionCode), null);
    }

    private static TourSpotDetail detail(String title, int type, String regionCode) {
        TourSpotDetail spot = new TourSpotDetail();
        ReflectionTestUtils.setField(spot, "contentId", "target");
        ReflectionTestUtils.setField(spot, "title", title);
        ReflectionTestUtils.setField(spot, "contentTypeId", type);
        ReflectionTestUtils.setField(spot, "regionCode", regionCode);
        ReflectionTestUtils.setField(spot, "regionName", switch (regionCode.substring(0, 2)) {
            case "11" -> "서울특별시 종로구";
            case "26" -> "부산광역시";
            default -> "경상북도 경주시";
        });
        return spot;
    }

    private void stop(String id, String name, String address) {
        course.add(place("TMAP", id, name, address));
    }

    private static SavedPlace place(String source, String id, String name, String address) {
        SavedPlace place = new SavedPlace();
        ReflectionTestUtils.setField(place, "sourceType", source);
        ReflectionTestUtils.setField(place, "externalPlaceId", id);
        ReflectionTestUtils.setField(place, "name", name);
        ReflectionTestUtils.setField(place, "address", address);
        if ("TMAP".equals(source)) {
            ReflectionTestUtils.setField(place, "lat", new BigDecimal("37.57"));
            ReflectionTestUtils.setField(place, "lng", new BigDecimal("126.98"));
        }
        return place;
    }

    private void spot(String contentId, String title, int type, String regionCode, String away) {
        TasteSpot spot = new TasteSpot();
        ReflectionTestUtils.setField(spot, "contentId", contentId);
        ReflectionTestUtils.setField(spot, "title", title);
        ReflectionTestUtils.setField(spot, "contentTypeId", type);
        ReflectionTestUtils.setField(spot, "regionCode", regionCode);
        ReflectionTestUtils.setField(spot, "mapy", new BigDecimal("37.57").add(new BigDecimal(away)));
        ReflectionTestUtils.setField(spot, "mapx", new BigDecimal("126.98"));
        spots.add(spot);
    }

    private static RegionRow region(String code, String sido, String sidoName, String sigungu, int level) {
        RegionRow row = new RegionRow();
        ReflectionTestUtils.setField(row, "regionCode", code);
        ReflectionTestUtils.setField(row, "sidoCode", sido);
        ReflectionTestUtils.setField(row, "sidoName", sidoName);
        ReflectionTestUtils.setField(row, "sigunguName", sigungu);
        ReflectionTestUtils.setField(row, "level", level);
        return row;
    }

    private static void assertCount(SpotTaste.Count count, String name, int expected) {
        assertThat(count.getName()).isEqualTo(name);
        assertThat(count.getCount()).isEqualTo(expected);
    }
}
