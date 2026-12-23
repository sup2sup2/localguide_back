package com.masil.course.service;

import java.text.Normalizer;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.masil.course.client.TmapClient;
import com.masil.course.domain.TravelMode;
import com.masil.course.dto.CourseOptimizeResponse;
import com.masil.course.dto.CoursePlaceRequest;
import com.masil.course.dto.CourseRouteRequest;
import com.masil.course.dto.CourseRouteResponse;
import com.masil.course.dto.CourseStopRequest;
import com.masil.course.dto.RoutePoint;
import com.masil.course.dto.TmapPlacePageResponse;
import com.masil.course.support.RouteCache;
import com.masil.course.support.StopOrder;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import lombok.RequiredArgsConstructor;

/** 코스 편집 화면에서 쓰는 장소 검색·순서 추천·경로 조회(F201)입니다. 아무것도 저장하지 않습니다. */
@Service
@RequiredArgsConstructor
public class CourseRouteService {
    private static final int MAX_KEYWORD_LENGTH = 100;
    private static final int MAX_PLACE_PAGE = 200;
    private final TmapClient tmap;
    private final RouteCache cache = new RouteCache(Duration.ofMinutes(10), 100, System::nanoTime);

    public TmapPlacePageResponse searchPlaces(String keyword, int page) {
        // 맥에서 복사한 글자(NFD)는 완성된 글자로 바꿔 찾고 셉니다.
        String stripped = keyword == null ? "" : Normalizer.normalize(keyword, Normalizer.Form.NFC).strip();
        if (stripped.isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        if (stripped.codePointCount(0, stripped.length()) > MAX_KEYWORD_LENGTH) {
            throw new BusinessException(ErrorCode.KEYWORD_TOO_LONG);
        }
        if (page < 1 || page > MAX_PLACE_PAGE) {
            throw new BusinessException(ErrorCode.INVALID_PAGE_REQUEST);
        }
        return tmap.searchPlaces(stripped, page);
    }

    public CourseOptimizeResponse optimize(CourseRouteRequest request) {
        LocalDateTime departureTime = departureTime(request);
        RoutePoint departure = point(request.getDeparture());
        RoutePoint arrival = point(request.getArrival());
        List<RoutePoint> stops = stops(request);
        if (stops.size() < 2) {
            // 하나뿐이면 바꿀 순서가 없습니다.
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        if (TravelMode.from(request.getTravelMode()) == TravelMode.WALK) {
            List<Integer> order = StopOrder.shortest(departure, arrival, stops);
            return new CourseOptimizeResponse(order, walk(departure, arrival, order.stream().map(stops::get).toList()));
        }
        String key = "optimize " + key(departureTime, departure, arrival, stops);
        Optional<CourseOptimizeResponse> cached = cache.get(key, CourseOptimizeResponse.class);
        if (cached.isPresent()) {
            return cached.get();
        }
        CourseOptimizeResponse result = tmap.optimize(departureTime, departure, arrival, stops);
        cache.put(key, result);
        // 추천 순서를 그대로 적용한 화면이 경로를 다시 물어도 TMAP을 부르지 않게 합니다.
        List<RoutePoint> reordered = result.getStopOrder().stream().map(stops::get).toList();
        cache.put("route " + key(departureTime, departure, arrival, reordered), result.getRoute());
        return result;
    }

    public CourseRouteResponse route(CourseRouteRequest request) {
        LocalDateTime departureTime = departureTime(request);
        RoutePoint departure = point(request.getDeparture());
        RoutePoint arrival = point(request.getArrival());
        List<RoutePoint> stops = stops(request);
        if (TravelMode.from(request.getTravelMode()) == TravelMode.WALK) {
            return walk(departure, arrival, stops);
        }
        String key = "route " + key(departureTime, departure, arrival, stops);
        Optional<CourseRouteResponse> cached = cache.get(key, CourseRouteResponse.class);
        if (cached.isPresent()) {
            return cached.get();
        }
        CourseRouteResponse result = tmap.route(departureTime, departure, arrival, stops);
        cache.put(key, result);
        return result;
    }

    /** 걷는 시간은 출발 시각과 상관없으므로 시각이 달라도 같은 결과를 씁니다. */
    private CourseRouteResponse walk(RoutePoint departure, RoutePoint arrival, List<RoutePoint> stops) {
        String key = "walk" + key(departure, arrival, stops);
        Optional<CourseRouteResponse> cached = cache.get(key, CourseRouteResponse.class);
        if (cached.isPresent()) {
            return cached.get();
        }
        CourseRouteResponse result = tmap.walk(departure, arrival, stops);
        cache.put(key, result);
        return result;
    }

    /** TMAP은 분 단위 출발 시각을 받습니다. */
    private static LocalDateTime departureTime(CourseRouteRequest request) {
        return CourseService.departureTime(request.getDepartureTime()).truncatedTo(ChronoUnit.MINUTES);
    }

    private static RoutePoint point(CoursePlaceRequest place) {
        CourseService.require(place);
        return new RoutePoint(CourseService.latitude(place.getLat()), CourseService.longitude(place.getLng()));
    }

    private static List<RoutePoint> stops(CourseRouteRequest request) {
        List<CourseStopRequest> stops = request.getStops() == null ? List.of() : request.getStops();
        if (stops.size() > CourseService.MAX_STOPS) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        return stops.stream().map(CourseService::require)
                .map(stop -> new RoutePoint(CourseService.latitude(stop.getLat()),
                        CourseService.longitude(stop.getLng())))
                .toList();
    }

    private static String key(LocalDateTime departureTime, RoutePoint departure, RoutePoint arrival,
                              List<RoutePoint> stops) {
        return departureTime + key(departure, arrival, stops);
    }

    private static String key(RoutePoint departure, RoutePoint arrival, List<RoutePoint> stops) {
        StringBuilder key = new StringBuilder();
        append(key, departure);
        stops.forEach(stop -> append(key, stop));
        append(key, arrival);
        return key.toString();
    }

    private static void append(StringBuilder key, RoutePoint point) {
        key.append(' ').append(point.getLat().toPlainString()).append(',').append(point.getLng().toPlainString());
    }
}
