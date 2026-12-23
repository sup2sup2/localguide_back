package com.masil.course.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.masil.course.client.GeminiClient;
import com.masil.course.client.TmapClient;
import com.masil.course.client.YoutubeClient;
import com.masil.course.dto.TmapPlacePageResponse;
import com.masil.course.dto.TmapPlaceResponse;
import com.masil.course.dto.VideoPlaceCandidate;
import com.masil.course.dto.VideoPlaceRequest;
import com.masil.course.dto.VideoPlaceResponse;
import com.masil.course.dto.VideoPlacesResponse;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.user.dao.UserDao;
import com.masil.user.domain.User;
import com.masil.user.support.UsageLimitKeys;

import tools.jackson.databind.json.JsonMapper;

class VideoPlaceServiceTest {
    private static final long USER = 1L;
    private static final long REJOINED = 9L;
    private final JsonMapper json = JsonMapper.builder().build();
    private YoutubeClient youtube;
    private GeminiClient gemini;
    private TmapClient tmap;
    private VideoPlaceService service;

    @BeforeEach
    void setUp() {
        youtube = mock(YoutubeClient.class);
        gemini = mock(GeminiClient.class);
        tmap = mock(TmapClient.class);
        service = new VideoPlaceService(youtube, gemini, tmap, limitKeys(), 50);
        when(gemini.isConfigured()).thenReturn(true);
        when(tmap.isConfigured()).thenReturn(true);
        when(youtube.title(any())).thenReturn("영월 여행");
        when(tmap.searchPlaces(anyString(), anyInt())).thenReturn(page());
    }

    @Test
    void onlyPlacesFoundInTmapGetCoordinates() {
        found(place("서부순대", "강원 영월군"), place("없는 가게", "강원 영월군"), place("청령포", ""));
        when(tmap.searchPlaces("강원 영월군 서부순대", 1))
                .thenReturn(page(poi("1", "서부순대국밥 본점", "강원 원주시 1"), poi("2", "서부순대집", "강원 영월군 영월읍 1")));
        when(tmap.searchPlaces("청령포", 1)).thenReturn(page(poi("3", "청령포주차장", "강원 영월군"), poi("4", "청령포", "강원 영월군")));

        VideoPlacesResponse result = service.findPlaces(USER, request("aaaaaaaaaaa"));
        assertThat(result.getTitle()).isEqualTo("영월 여행");
        assertThat(result.getPlaces()).extracting(VideoPlaceResponse::getName)
                .containsExactly("서부순대", "없는 가게", "청령포");
        assertThat(result.getPlaces().stream().map(VideoPlaceServiceTest::id).toList())
                .containsExactly("2", null, "4");
    }

    @Test
    void sameNameInAnotherRegionIsNotUsed() {
        found(place("중앙시장", "강원특별자치도 영월군"), place("부산역", "부산광역시"), place("부산근현대역사관", "부산 중구"));
        when(tmap.searchPlaces("중앙시장", 1)).thenReturn(page(poi("1", "중앙시장", "강원 속초시 1")));
        when(tmap.searchPlaces("부산광역시 부산역", 1)).thenReturn(page(poi("2", "부산역", "부산 동구 1")));
        when(tmap.searchPlaces("부산 중구 부산근현대역사관", 1)).thenReturn(page(poi("3", "부산", "부산 중구 1")));

        assertThat(service.findPlaces(USER, request("aaaaaaaaaaa")).getPlaces().stream()
                .map(VideoPlaceServiceTest::id).toList()).containsExactly(null, "2", null);
    }

    /** TMAP은 시/도를 "서울", "세종시", "전남광주"처럼 적습니다. */
    @Test
    void cityNamesMatchHoweverTheyAreWritten() {
        for (String[] pair : new String[][] {{"서울시", "서울 종로구 사직로 161"}, {"서울특별시 종로구", "서울 종로구 사직로 161"},
                {"부산시", "부산 해운대구 1"}, {"세종시", "세종시 다솜로 216"}, {"세종특별자치시", "세종시 다솜로 216"},
                {"광주광역시 동구", "전남광주 동구 문화전당로 38"}, {"광주시", "전남광주 동구 문화전당로 38"},
                {"광주시", "경기 광주시 남한산성면 1"}, {"경기도 광주시", "경기 광주시 남한산성면 1"}, {"제주도 제주시", "제주 제주시 조천읍 1"},
                {",", "부산 중구 1"}}) {
            assertThat(matches(pair[0], pair[1])).as(pair[0] + " / " + pair[1]).isTrue();
        }
        for (String[] pair : new String[][] {{"서울시", "부산 중구 1"}, {"부산 중구", "대구 중구 1"},
                {"경기도 광주시", "전남광주 동구 1"}, {"광주광역시", "경기 광주시 1"}, {"서울시", null}}) {
            assertThat(matches(pair[0], pair[1])).as(pair[0] + " / " + pair[1]).isFalse();
        }
    }

    /** 인천은 2026년 7월에 구 이름이 바뀌었습니다. 다른 도시의 중구·동구·서구는 그대로입니다. */
    @Test
    void oldIncheonDistrictNamesMatchTheNewOnes() {
        for (String[] pair : new String[][] {{"인천 중구", "인천 제물포구 차이나타운로 1"}, {"인천광역시 중구", "인천 영종구 1"},
                {"인천 동구", "인천 제물포구 1"}, {"인천시 서구", "인천 서해구 1"}, {"인천 서구", "인천 검단구 1"},
                {"인천 중구", "인천 중구 1"}, {"인천 제물포구", "인천 제물포구 1"}}) {
            assertThat(matches(pair[0], pair[1])).as(pair[0] + " / " + pair[1]).isTrue();
        }
        for (String[] pair : new String[][] {{"인천 중구", "인천 연수구 1"}, {"인천 동구", "인천 영종구 1"},
                {"인천 서구", "인천 제물포구 1"}, {"인천 중구", "부산 중구 1"}, {"부산 중구", "인천 제물포구 1"},
                {"인천 중구", null}}) {
            assertThat(matches(pair[0], pair[1])).as(pair[0] + " / " + pair[1]).isFalse();
        }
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

    private boolean matches(String region, String address) {
        VideoPlaceService fresh = new VideoPlaceService(youtube, gemini, tmap, limitKeys(), 50);
        found(place("중앙시장", region));
        when(tmap.searchPlaces(anyString(), anyInt())).thenReturn(page(poi("1", "중앙시장", address)));
        return id(fresh.findPlaces(USER, request("aaaaaaaaaaa")).getPlaces().getFirst()) != null;
    }

    @Test
    void villageAddressesAreNotPlaces() {
        found(place("팔괴리", "강원 영월군"), place("옛날우동", ""));
        when(tmap.searchPlaces("강원 영월군 팔괴리", 1)).thenReturn(page(poi("1", "영월군 영월읍 팔괴리", "강원 영월군")));
        when(tmap.searchPlaces("옛날우동", 1)).thenReturn(page(poi("2", "옛날우동", "강원 영월군 영월읍 단종로 20")));
        assertThat(service.findPlaces(USER, request("aaaaaaaaaaa")).getPlaces().stream()
                .map(VideoPlaceServiceTest::id).toList()).containsExactly(null, "2");
    }

    @Test
    void samePlaceIsListedOnce() {
        found(place("장릉", ""), place("영월 장릉", ""));
        when(tmap.searchPlaces(anyString(), anyInt())).thenReturn(page(poi("1", "장릉", "강원 영월군")));
        assertThat(service.findPlaces(USER, request("aaaaaaaaaaa")).getPlaces()).hasSize(1);
    }

    @Test
    void aVideoIsAnalyzedOnceEvenWhenTmapFailsAtFirst() {
        found(place("청령포", ""));
        when(tmap.searchPlaces(anyString(), anyInt())).thenThrow(new BusinessException(ErrorCode.TMAP_UNAVAILABLE))
                .thenReturn(page(poi("4", "청령포", "강원 영월군")));
        assertCode(() -> service.findPlaces(USER, request("aaaaaaaaaaa")), ErrorCode.TMAP_UNAVAILABLE);
        assertThat(id(service.findPlaces(USER, request("aaaaaaaaaaa")).getPlaces().getFirst())).isEqualTo("4");
        service.findPlaces(2L, request("aaaaaaaaaaa"));
        verify(gemini, times(1)).findPlaces(any());
    }

    /** 장소 찾기까지 끝난 영상은 TMAP도 다시 부르지 않습니다. 하루 한도가 있는 호출입니다. */
    @Test
    void placesOfAFinishedVideoAreNotSearchedAgain() {
        found(place("청령포", "강원 영월군"), place("없는 가게", "강원 영월군"));
        when(tmap.searchPlaces("강원 영월군 청령포", 1)).thenReturn(page(poi("4", "청령포", "강원 영월군")));
        VideoPlacesResponse first = service.findPlaces(USER, request("aaaaaaaaaaa"));
        verify(tmap, times(3)).searchPlaces(anyString(), anyInt());

        VideoPlacesResponse second = service.findPlaces(2L, request("aaaaaaaaaaa"));
        assertThat(second).usingRecursiveComparison().isEqualTo(first);
        verify(tmap, times(3)).searchPlaces(anyString(), anyInt());
    }

    @Test
    void dailyLimitCountsEveryNewRequestToGemini() {
        when(youtube.title("missing____")).thenThrow(new BusinessException(ErrorCode.VIDEO_NOT_AVAILABLE));
        assertCode(() -> service.findPlaces(USER, request("missing____")), ErrorCode.VIDEO_NOT_AVAILABLE);
        when(gemini.findPlaces("failed_____")).thenThrow(new BusinessException(ErrorCode.VIDEO_ANALYSIS_UNAVAILABLE));
        assertCode(() -> service.findPlaces(USER, request("failed_____")), ErrorCode.VIDEO_ANALYSIS_UNAVAILABLE);
        for (int i = 1; i < VideoPlaceService.DAILY_LIMIT; i++) {
            service.findPlaces(USER, request("video_____" + i));
        }
        assertCode(() -> service.findPlaces(USER, request("one_too_man")), ErrorCode.VIDEO_ANALYSIS_LIMITED);
        assertCode(() -> service.findPlaces(REJOINED, request("one_too_man")), ErrorCode.VIDEO_ANALYSIS_LIMITED);
        assertThat(service.findPlaces(USER, request("video_____1")).getPlaces()).isEmpty();
        service.findPlaces(2L, request("one_too_man"));
        verify(gemini, times(VideoPlaceService.DAILY_LIMIT + 1)).findPlaces(any());
    }

    @Test
    void theWholeServerStopsAtItsDailyLimit() {
        VideoPlaceService small = new VideoPlaceService(youtube, gemini, tmap, limitKeys(), 2);
        small.findPlaces(1L, request("video_____1"));
        small.findPlaces(2L, request("video_____2"));
        assertCode(() -> small.findPlaces(3L, request("video_____3")), ErrorCode.VIDEO_ANALYSIS_LIMITED);
        assertThat(small.findPlaces(3L, request("video_____1")).getPlaces()).isEmpty();
        verify(gemini, times(2)).findPlaces(any());
    }

    @Test
    void geminiIsNotCalledWithoutATmapKey() {
        when(tmap.isConfigured()).thenReturn(false);
        assertCode(() -> service.findPlaces(USER, request("aaaaaaaaaaa")), ErrorCode.TMAP_UNAVAILABLE);
        verify(gemini, never()).findPlaces(any());
        verifyNoInteractions(youtube);
    }

    @Test
    void badLinksMissingVideosAndMissingKeysDoNotReachGemini() {
        assertCode(() -> service.findPlaces(USER, null), ErrorCode.INVALID_REQUEST);
        assertCode(() -> service.findPlaces(USER, json.readValue("{}", VideoPlaceRequest.class)),
                ErrorCode.INVALID_REQUEST);
        assertCode(() -> service.findPlaces(USER, request("short")), ErrorCode.INVALID_REQUEST);
        when(youtube.title(any())).thenThrow(new BusinessException(ErrorCode.VIDEO_NOT_AVAILABLE));
        assertCode(() -> service.findPlaces(USER, request("aaaaaaaaaaa")), ErrorCode.VIDEO_NOT_AVAILABLE);
        when(gemini.isConfigured()).thenReturn(false);
        assertCode(() -> service.findPlaces(USER, request("aaaaaaaaaaa")), ErrorCode.VIDEO_ANALYSIS_UNAVAILABLE);
        verify(gemini, never()).findPlaces(any());
        verify(tmap, never()).searchPlaces(anyString(), anyInt());
    }

    private void found(VideoPlaceCandidate... places) {
        when(gemini.findPlaces(any())).thenReturn(List.of(places));
    }

    private VideoPlaceRequest request(String videoId) {
        return json.readValue("{\"videoUrl\":\"https://youtu.be/" + videoId + "\"}", VideoPlaceRequest.class);
    }

    private static VideoPlaceCandidate place(String name, String region) {
        return new VideoPlaceCandidate(name, region, 10);
    }

    private static TmapPlaceResponse poi(String id, String name, String address) {
        return new TmapPlaceResponse("TMAP", id, name, address, new BigDecimal("37.1"), new BigDecimal("128.4"));
    }

    private static TmapPlacePageResponse page(TmapPlaceResponse... places) {
        return new TmapPlacePageResponse(Arrays.asList(places), 1, TmapClient.PLACE_PAGE_SIZE, places.length, 1);
    }

    private static String id(VideoPlaceResponse place) {
        return place.getPlace() == null ? null : place.getPlace().getExternalPlaceId();
    }

    private static void assertCode(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(expected));
    }
}
