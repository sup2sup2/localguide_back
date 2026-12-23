package com.masil.course.service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.masil.course.client.GeminiClient;
import com.masil.course.client.TmapClient;
import com.masil.course.client.YoutubeClient;
import com.masil.course.dto.TmapPlaceResponse;
import com.masil.course.dto.VideoPlaceCandidate;
import com.masil.course.dto.VideoPlaceRequest;
import com.masil.course.dto.VideoPlaceResponse;
import com.masil.course.dto.VideoPlacesResponse;
import com.masil.course.support.AiUsageLimit;
import com.masil.course.support.RouteCache;
import com.masil.course.support.YoutubeLink;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.user.support.UsageLimitKeys;

import lombok.AllArgsConstructor;

/**
 * 유튜브 여행 영상에 나온 장소를 코스 경유지 후보로 바꿉니다. 아무것도 저장하지 않습니다.
 * AI가 답한 이름은 틀릴 수 있으므로 TMAP에서 이름과 지역이 맞는 장소를 찾은 것만 좌표를 붙입니다.
 */
@Service
public class VideoPlaceService {
    static final int DAILY_LIMIT = 10;
    private static final int MAX_RUNNING = 3;
    /** "영월군 영월읍 팔괴리"처럼 장소가 아니라 마을 주소인 검색 결과입니다. */
    private static final Pattern VILLAGE = Pattern.compile("(.*[시군구] )?(.*[읍면] )?\\S+[읍면동리]");
    /** 이름만으로 시/도를 알 수 있는 도시입니다. "서울", "서울시", "서울특별시"를 같은 곳으로 봅니다. */
    private static final Pattern METRO =
            Pattern.compile("(서울|부산|대구|인천|광주|대전|울산|세종)(시|특별시|광역시|특별자치시)?");
    /** 2026년 7월에 바뀐 인천의 구입니다. AI는 옛 이름으로, TMAP은 새 이름으로 답할 수 있습니다. */
    private static final Map<String, List<String>> INCHEON_RENAMED = Map.of(
            "중구", List.of("중구", "제물포구", "영종구"),
            "동구", List.of("동구", "제물포구"),
            "서구", List.of("서구", "서해구", "검단구"));
    private final YoutubeClient youtube;
    private final GeminiClient gemini;
    private final TmapClient tmap;
    /** 같은 영상을 다시 분석하지 않습니다. TMAP이 실패해 다시 요청해도 AI는 부르지 않습니다. */
    private final RouteCache cache = new RouteCache(Duration.ofHours(24), 200, System::nanoTime);
    /** 장소 찾기까지 끝난 응답입니다. 영상 하나에 TMAP을 30번까지 부르므로 다시 찾지 않습니다. TMAP이 실패하면 저장하지 않습니다. */
    private final RouteCache found = new RouteCache(Duration.ofHours(24), 200, System::nanoTime);
    private final UsageLimitKeys limitKeys;
    private final AiUsageLimit limit;

    /** 서버 전체의 하루 횟수는 팀이 함께 쓰는 Gemini 크레딧에 맞춰 설정으로 바꿀 수 있습니다. */
    public VideoPlaceService(YoutubeClient youtube, GeminiClient gemini, TmapClient tmap, UsageLimitKeys limitKeys,
                             @Value("${masil.gemini.daily-limit:50}") int dailyTotal) {
        this.youtube = youtube;
        this.gemini = gemini;
        this.tmap = tmap;
        this.limitKeys = limitKeys;
        limit = new AiUsageLimit(DAILY_LIMIT, dailyTotal, MAX_RUNNING, 1,
                () -> LocalDate.now(ZoneId.of("Asia/Seoul")));
    }

    public VideoPlacesResponse findPlaces(long userId, VideoPlaceRequest request) {
        String videoId = Optional.ofNullable(request).map(VideoPlaceRequest::getVideoUrl)
                .flatMap(YoutubeLink::videoId)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_REQUEST));
        return found.get(videoId, VideoPlacesResponse.class).orElseGet(() -> {
            VideoPlacesResponse response = search(userId, videoId);
            found.put(videoId, response);
            return response;
        });
    }

    private VideoPlacesResponse search(long userId, String videoId) {
        Analysis analysis = cache.get(videoId, Analysis.class).orElseGet(() -> analyze(userId, videoId));
        List<VideoPlaceResponse> places = new ArrayList<>();
        Set<String> placeIds = new HashSet<>();
        for (VideoPlaceCandidate candidate : analysis.places) {
            TmapPlaceResponse place = match(candidate).orElse(null);
            if (place == null || placeIds.add(place.getExternalPlaceId())) {
                places.add(new VideoPlaceResponse(candidate.getName(), candidate.getRegion(), candidate.getSeconds(),
                        place));
            }
        }
        return new VideoPlacesResponse(videoId, analysis.title, places);
    }

    private Analysis analyze(long userId, String videoId) {
        if (!gemini.isConfigured()) {
            throw new BusinessException(ErrorCode.VIDEO_ANALYSIS_UNAVAILABLE);
        }
        if (!tmap.isConfigured()) {
            // 장소를 찾을 수 없으면 분석해도 쓸 수 없으므로 AI를 부르기 전에 멈춥니다.
            throw new BusinessException(ErrorCode.TMAP_UNAVAILABLE);
        }
        String limitKey = limitKeys.of(userId);
        if (!limit.tryStart(limitKey)) {
            throw new BusinessException(ErrorCode.VIDEO_ANALYSIS_LIMITED);
        }
        boolean sent = false;
        try {
            String title = youtube.title(videoId);
            sent = true;
            Analysis analysis = new Analysis(title, gemini.findPlaces(videoId));
            cache.put(videoId, analysis);
            return analysis;
        } finally {
            limit.finish(limitKey, sent);
        }
    }

    /** 지역을 붙여 찾고, 없으면 이름만으로 한 번 더 찾습니다. */
    private Optional<TmapPlaceResponse> match(VideoPlaceCandidate candidate) {
        String name = candidate.getName();
        if (candidate.getRegion().isEmpty()) {
            return search(name, candidate);
        }
        return search(candidate.getRegion() + " " + name, candidate).or(() -> search(name, candidate));
    }

    private Optional<TmapPlaceResponse> search(String keyword, VideoPlaceCandidate candidate) {
        List<TmapPlaceResponse> results = tmap.searchPlaces(keyword, 1).getContent().stream()
                .filter(place -> inRegion(place.getAddress(), candidate.getRegion()) && !isVillage(place)).toList();
        String name = normalize(candidate.getName());
        return results.stream().filter(place -> normalize(place.getPlaceName()).equals(name)).findFirst()
                .or(() -> results.stream().filter(place -> similar(name, normalize(place.getPlaceName()))).findFirst());
    }

    /** 한쪽 이름이 다른 쪽에 들어 있으면 같은 곳으로 봅니다(태종대 ↔ 태종대유원지). */
    private static boolean similar(String name, String found) {
        if (name.length() < 2 || found.length() < 2) {
            return false;
        }
        // 찾은 이름이 훨씬 짧으면 다른 곳입니다(부산 ↔ 부산근현대역사관).
        return found.contains(name) || (name.contains(found) && found.length() * 2 >= name.length());
    }

    /** 마을은 번지가 없는 주소로 나옵니다. 이름만 비슷한 가게(예: 우동)는 주소에 번지가 있어 남습니다. */
    private static boolean isVillage(TmapPlaceResponse place) {
        return VILLAGE.matcher(place.getPlaceName()).matches()
                && (place.getAddress() == null || !place.getAddress().matches(".*\\d.*"));
    }

    private static String normalize(String name) {
        return name.replaceAll("[^\\p{L}\\p{N}]", "").toLowerCase();
    }

    /**
     * 이름이 같은 다른 지역의 장소를 고르지 않도록 특별시·광역시와 시/군/구를 비교합니다. 모르는 값은 통과시킵니다.
     * TMAP은 시/도를 "서울", "세종시", "전남광주"처럼 적으므로 도시 이름이 들어 있는지만 봅니다.
     * "광주시"는 광주광역시일 수도, 경기 광주시일 수도 있어 둘 다 받습니다.
     */
    private static boolean inRegion(String address, String region) {
        // -1을 주지 않으면 ","만 있을 때 빈 배열이 됩니다.
        String[] parts = region.split("[\\s,]+", -1);
        Matcher metro = METRO.matcher(parts[0]);
        boolean inMetro = metro.matches();
        String district = null;
        for (int i = inMetro ? 1 : 0; i < parts.length; i++) {
            if (parts[i].matches(".+[시군구]") && !parts[i].matches(".+(특별시|광역시|자치시)")) {
                district = parts[i];
            }
        }
        if (inMetro && (address == null
                || !(address.split(" ")[0].contains(metro.group(1)) || address.contains(parts[0])))) {
            return false;
        }
        if (district == null) {
            return true;
        }
        if (address == null) {
            return false;
        }
        List<String> names = inMetro && "인천".equals(metro.group(1))
                ? INCHEON_RENAMED.getOrDefault(district, List.of(district)) : List.of(district);
        return names.stream().anyMatch(address::contains);
    }

    @AllArgsConstructor
    private static class Analysis {
        private final String title;
        private final List<VideoPlaceCandidate> places;
    }
}
