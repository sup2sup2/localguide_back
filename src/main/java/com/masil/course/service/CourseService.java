package com.masil.course.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.masil.course.dao.CourseDao;
import com.masil.course.domain.TravelMode;
import com.masil.course.dto.CourseIdResponse;
import com.masil.course.dto.CoursePlaceRequest;
import com.masil.course.dto.CoursePointResponse;
import com.masil.course.dto.CourseRequest;
import com.masil.course.dto.CourseResponse;
import com.masil.course.dto.CourseRow;
import com.masil.course.dto.CourseStopRequest;
import com.masil.course.dto.CourseStopWrite;
import com.masil.course.dto.CourseWrite;
import com.masil.course.dto.MyCourseResponse;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.global.text.VisibleText;

import lombok.RequiredArgsConstructor;
import tools.jackson.databind.ObjectMapper;

/**
 * 여행 코스 저장·조회·수정·삭제(F201)입니다.
 * 작성자가 아니면 공개 연결(숨김이 아닌 추천 글·모집 글)이 있을 때만 출발 시각을 뺀 상세를 볼 수 있고, 없으면 코스가 없는 것처럼 404입니다.
 */
@Service
@RequiredArgsConstructor
public class CourseService {
    static final int MAX_STOPS = 10;
    static final int MAX_POLYLINE_POINTS = 20_000;
    private static final Set<String> SOURCE_TYPES = Set.of("TOUR_API", "TMAP");
    private static final BigDecimal MAX_LAT = BigDecimal.valueOf(90);
    private static final BigDecimal MAX_LNG = BigDecimal.valueOf(180);
    private static final int MAX_COORDINATE_SCALE = 30;

    private final CourseDao courses;
    private final ObjectMapper json;

    @Transactional
    public CourseIdResponse create(long userId, CourseRequest request) {
        CourseWrite course = toCourse(userId, request);
        List<CourseStopWrite> stops = toStops(request.getStops());
        courses.insertCourse(course);
        insertStops(course.getCourseId(), stops);
        return new CourseIdResponse(Long.toString(course.getCourseId()));
    }

    /** viewerId는 로그인하지 않았으면 null입니다. */
    @Transactional(readOnly = true)
    public CourseResponse get(Long viewerId, long courseId) {
        CourseRow course = courses.findCourse(courseId).orElseThrow(CourseService::notFound);
        boolean owner = viewerId != null && viewerId == course.getUserId();
        if (!owner && !courses.hasPublicLink(courseId)) {
            throw notFound();
        }
        return toResponse(course, owner);
    }

    /**
     * 경유지는 요청 순서대로 통째로 바꿉니다.
     * READ COMMITTED로 실행합니다. REPEATABLE READ에서는 경유지를 지울 때 이웃 코스의 경유지가 들어갈 자리까지 잠겨
     * 동시에 고치는 코스끼리 교착합니다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CourseResponse update(long userId, long courseId, CourseRequest request) {
        lockOwnCourse(userId, courseId);
        CourseWrite course = toCourse(userId, request);
        List<CourseStopWrite> stops = toStops(request.getStops());
        courses.updateCourse(courseId, course);
        courses.deleteStops(courseId);
        insertStops(courseId, stops);
        return toResponse(courses.findCourse(courseId).orElseThrow(CourseService::notFound), true);
    }

    /** 연결된 추천 글이나 취소하지 않은 모집 글이 남아 있으면(숨김 글 포함) 지우지 않습니다. */
    @Transactional
    public void delete(long userId, long courseId) {
        lockOwnCourse(userId, courseId);
        if (courses.countLinkedPosts(courseId) > 0) {
            throw new BusinessException(ErrorCode.COURSE_IN_USE);
        }
        courses.deleteCourse(courseId);
    }

    @Transactional(readOnly = true)
    public List<MyCourseResponse> findMine(long userId) {
        return courses.findMine(userId);
    }

    /**
     * 추천 글·모집 글에 연결할 코스가 본인 것인지 확인하고, 호출한 트랜잭션이 끝날 때까지 행을 잠급니다.
     * 그동안 코스가 지워지지 않습니다. 남의 코스는 수정·삭제와 같은 403·404입니다.
     */
    @Transactional
    public void requireOwn(long userId, long courseId) {
        lockOwnCourse(userId, courseId);
    }

    /** 남의 코스는 공개 중이면 403, 아니면 있다는 것도 알리지 않도록 404입니다. */
    private void lockOwnCourse(long userId, long courseId) {
        CourseRow course = courses.findCourseForUpdate(courseId).orElseThrow(CourseService::notFound);
        if (course.getUserId() == userId) {
            return;
        }
        throw courses.hasPublicLink(courseId) ? new BusinessException(ErrorCode.FORBIDDEN) : notFound();
    }

    private void insertStops(long courseId, List<CourseStopWrite> stops) {
        if (!stops.isEmpty()) {
            courses.insertStops(courseId, stops);
        }
    }

    private CourseResponse toResponse(CourseRow course, boolean owner) {
        return CourseResponse.builder()
                .courseId(Long.toString(course.getCourseId()))
                .title(course.getTitle())
                .editable(owner)
                .departure(new CoursePointResponse(course.getDepartureName(), course.getDepartureLat(),
                        course.getDepartureLng()))
                .arrival(new CoursePointResponse(course.getArrivalName(), course.getArrivalLat(),
                        course.getArrivalLng()))
                .departureTime(owner ? course.getDepartureTime() : null)
                .travelMode(course.getTravelMode())
                .totalDistanceM(course.getTotalDistanceM())
                .totalDurationSec(course.getTotalDurationSec())
                .routePolyline(course.getRoutePolyline() == null ? null : json.readTree(course.getRoutePolyline()))
                .stops(courses.findStops(course.getCourseId()))
                .createdAt(course.getCreatedAt())
                .updatedAt(course.getUpdatedAt())
                .build();
    }

    // ---- 요청 검증·변환 (실패하면 400 INVALID_REQUEST) ----

    CourseWrite toCourse(long userId, CourseRequest request) {
        if (request == null) {
            throw invalid();
        }
        CoursePlaceRequest departure = require(request.getDeparture());
        CoursePlaceRequest arrival = require(request.getArrival());
        LocalDateTime departureTime = departureTime(request.getDepartureTime()).truncatedTo(ChronoUnit.SECONDS);
        return CourseWrite.builder()
                .userId(userId)
                .title(text(request.getTitle(), 100))
                .departureName(text(departure.getName(), 150))
                .departureLat(latitude(departure.getLat()))
                .departureLng(longitude(departure.getLng()))
                .arrivalName(text(arrival.getName(), 150))
                .arrivalLat(latitude(arrival.getLat()))
                .arrivalLng(longitude(arrival.getLng()))
                .departureTime(departureTime)
                .travelMode(TravelMode.from(request.getTravelMode()))
                .totalDistanceM(nonNegative(request.getTotalDistanceM(), 0))
                .totalDurationSec(nonNegative(request.getTotalDurationSec(), 0))
                .routePolyline(polyline(request.getRoutePolyline()))
                .build();
    }

    List<CourseStopWrite> toStops(List<CourseStopRequest> requests) {
        if (requests == null) {
            return List.of();
        }
        if (requests.size() > MAX_STOPS) {
            throw invalid();
        }
        List<CourseStopWrite> stops = new ArrayList<>();
        for (CourseStopRequest stop : requests) {
            // Set.of()는 contains(null)에서 예외가 납니다.
            if (stop == null || stop.getSourceType() == null || !SOURCE_TYPES.contains(stop.getSourceType())) {
                throw invalid();
            }
            stops.add(CourseStopWrite.builder()
                    .stopOrder(stops.size() + 1)
                    .sourceType(stop.getSourceType())
                    .externalPlaceId(text(stop.getExternalPlaceId(), 50))
                    .placeName(text(stop.getPlaceName(), 150))
                    .address(optionalText(stop.getAddress(), 255))
                    .lat(latitude(stop.getLat()))
                    .lng(longitude(stop.getLng()))
                    .legDistanceM(nonNegative(stop.getLegDistanceM(), null))
                    .legDurationSec(nonNegative(stop.getLegDurationSec(), null))
                    .build());
        }
        return stops;
    }

    /** [경도, 위도] 쌍 배열을 JSON 문자열로 저장합니다. 없으면 null입니다. */
    private String polyline(List<List<Double>> points) {
        if (points == null || points.isEmpty()) {
            return null;
        }
        if (points.size() > MAX_POLYLINE_POINTS) {
            throw invalid();
        }
        for (List<Double> point : points) {
            // NaN은 어떤 비교도 거짓이므로 범위 안인지를 봅니다.
            if (point == null || point.size() != 2 || point.contains(null)
                    || !(Math.abs(point.get(0)) <= 180) || !(Math.abs(point.get(1)) <= 90)) {
                throw invalid();
            }
        }
        return json.writeValueAsString(points);
    }

    private static String text(String value, int max) {
        String stripped = value == null ? "" : value.strip();
        if (VisibleText.isBlank(stripped) || stripped.codePointCount(0, stripped.length()) > max) {
            throw invalid();
        }
        return stripped;
    }

    private static String optionalText(String value, int max) {
        return VisibleText.isBlank(value) ? null : text(value, max);
    }

    /** DATETIME에 저장할 수 있는 연도(1000~9999)여야 합니다. */
    static LocalDateTime departureTime(LocalDateTime value) {
        int year = require(value).getYear();
        if (year < 1000 || year > 9999) {
            throw invalid();
        }
        return value;
    }

    static BigDecimal latitude(BigDecimal value) {
        return coordinate(value, MAX_LAT);
    }

    static BigDecimal longitude(BigDecimal value) {
        return coordinate(value, MAX_LNG);
    }

    /**
     * DECIMAL(10,7)·(11,7)에 맞게 소수 7자리로 반올림합니다. 범위를 넘으면 400입니다.
     * 1e-9000000처럼 자릿수가 긴 값은 반올림이 오래 걸려 받지 않습니다.
     */
    private static BigDecimal coordinate(BigDecimal value, BigDecimal limit) {
        if (value == null || value.scale() > MAX_COORDINATE_SCALE || value.abs().compareTo(limit) > 0) {
            throw invalid();
        }
        return value.setScale(7, RoundingMode.HALF_UP);
    }

    private static Integer nonNegative(Integer value, Integer whenMissing) {
        if (value == null) {
            return whenMissing;
        }
        if (value < 0) {
            throw invalid();
        }
        return value;
    }

    static <T> T require(T value) {
        if (Objects.isNull(value)) {
            throw invalid();
        }
        return value;
    }

    private static BusinessException invalid() {
        return new BusinessException(ErrorCode.INVALID_REQUEST);
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND);
    }
}
