package com.masil.course.service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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
import com.masil.course.support.RouteCache;
import com.masil.course.support.VideoAnalysisLimit;
import com.masil.course.support.YoutubeLink;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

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
    private final YoutubeClient youtube;
    private final GeminiClient gemini;
    private final TmapClient tmap;
    /** 같은 영상을 다시 분석하지 않습니다. TMAP이 실패해 다시 요청해도 AI는 부르지 않습니다. */
    private final RouteCache cache = new RouteCache(Duration.ofHours(24), 200, System::nanoTime);
    private final VideoAnalysisLimit limit;

    /** 서버 전체의 하루 횟수는 팀이 함께 쓰는 Gemini 크레딧에 맞춰 설정으로 바꿀 수 있습니다. */
    public VideoPlaceService(YoutubeClient youtube, GeminiClient gemini, TmapClient tmap,
                             @Value("${masil.gemini.daily-limit:50}") int dailyTotal) {
        this.youtube = youtube;
        this.gemini = gemini;
        this.tmap = tmap;
        limit = new VideoAnalysisLimit(DAILY_LIMIT, dailyTotal, MAX_RUNNING,
                () -> LocalDate.now(ZoneId.of("Asia/Seoul")));
    }

    public VideoPlacesResponse findPlaces(long userId, VideoPlaceRequest request) {
        String videoId = Optional.ofNullable(request).map(VideoPlaceRequest::getVideoUrl)
                .flatMap(YoutubeLink::videoId)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_REQUEST));
        Analysis analysis = cache.get(videoId, Analysis.class).orElseGet(() -> analyze(userId, videoId));
        List<VideoPlaceResponse> places = new ArrayList<>();
        Set<String> found = new HashSet<>();
        for (VideoPlaceCandidate candidate : analysis.places) {
            TmapPlaceResponse place = match(candidate).orElse(null);
            if (place == null || found.add(place.getExternalPlaceId())) {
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
        if (!limit.tryStart(userId)) {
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
            limit.finish(userId, sent);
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
     * 이름이 같은 다른 지역의 장소를 고르지 않도록 시/군/구를 비교합니다.
     * 시/도는 "부산광역시"와 "부산"처럼 표기가 달라 비교하지 않습니다. 시/군/구를 모르면 통과시킵니다.
     */
    private static boolean inRegion(String address, String region) {
        String district = null;
        for (String part : region.split("[\\s,]+")) {
            if (part.matches(".+[시군구]") && !part.matches(".+(특별시|광역시|자치시)")) {
                district = part;
            }
        }
        return district == null || (address != null && address.contains(district));
    }

    @AllArgsConstructor
    private static class Analysis {
        private final String title;
        private final List<VideoPlaceCandidate> places;
    }
}
