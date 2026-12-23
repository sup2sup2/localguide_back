package com.masil.course.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.course.dao.CourseDao;
import com.masil.course.domain.TravelMode;
import com.masil.course.dto.CourseRequest;
import com.masil.course.dto.CourseRow;
import com.masil.course.dto.CourseStopWrite;
import com.masil.course.dto.CourseWrite;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import tools.jackson.databind.json.JsonMapper;

class CourseServiceTest {
    private static final long OWNER = 7L;
    private static final long OTHER = 8L;
    private static final long COURSE = 100L;
    private final JsonMapper json = JsonMapper.builder().build();
    private CourseDao courses;
    private CourseService service;

    @BeforeEach
    void setUp() {
        courses = mock(CourseDao.class);
        service = new CourseService(courses, json);
        doAnswer(invocation -> {
            CourseWrite course = invocation.getArgument(0);
            ReflectionTestUtils.setField(course, "courseId", COURSE);
            return null;
        }).when(courses).insertCourse(any());
    }

    // ---- 저장·검증 ----

    @Test
    void createStoresCourseAndNumbersStopsInRequestOrder() {
        var result = service.create(OWNER, request(body -> body.put("stops", List.of(
                stop("TMAP", "poi-2", "두 번째로 보낸 곳"), stop("TOUR_API", "126081", "  태종대  ")))));

        assertThat(result.getCourseId()).isEqualTo("100");
        ArgumentCaptor<CourseWrite> course = ArgumentCaptor.forClass(CourseWrite.class);
        verify(courses).insertCourse(course.capture());
        assertThat(course.getValue().getUserId()).isEqualTo(OWNER);
        assertThat(course.getValue().getDepartureLat()).isEqualTo(new BigDecimal("35.1151000"));
        assertThat(course.getValue().getRoutePolyline()).isEqualTo("[[129.0415,35.1151],[129.1604,35.1587]]");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<CourseStopWrite>> stops = ArgumentCaptor.forClass(List.class);
        verify(courses).insertStops(eq(COURSE), stops.capture());
        assertThat(stops.getValue()).extracting(CourseStopWrite::getStopOrder, CourseStopWrite::getPlaceName)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(1, "두 번째로 보낸 곳"),
                        org.assertj.core.groups.Tuple.tuple(2, "태종대"));
    }

    @Test
    void travelModeIsStoredAndDefaultsToCar() {
        service.create(OWNER, request(body -> body.put("travelMode", "WALK")));
        service.create(OWNER, request(body -> { }));

        ArgumentCaptor<CourseWrite> course = ArgumentCaptor.forClass(CourseWrite.class);
        verify(courses, times(2)).insertCourse(course.capture());
        assertThat(course.getAllValues()).extracting(CourseWrite::getTravelMode)
                .containsExactly(TravelMode.WALK, TravelMode.CAR);
    }

    @Test
    void createWithoutStopsOrRouteSkipsStopInsert() {
        service.create(OWNER, request(body -> {
            body.remove("stops");
            body.remove("routePolyline");
            body.remove("totalDistanceM");
        }));

        ArgumentCaptor<CourseWrite> course = ArgumentCaptor.forClass(CourseWrite.class);
        verify(courses).insertCourse(course.capture());
        assertThat(course.getValue().getRoutePolyline()).isNull();
        assertThat(course.getValue().getTotalDistanceM()).isZero();
        verify(courses, never()).insertStops(anyLong(), anyList());
    }

    @Test
    void rejectsInvalidRequestsBeforeTouchingDatabase() {
        List<Consumer<Map<String, Object>>> invalid = List.of(
                body -> body.put("title", " "),
                body -> body.put("title", "\u200B\u3164"),
                body -> body.put("title", "가".repeat(101)),
                body -> body.remove("departure"),
                body -> body.remove("departureTime"),
                body -> body.put("arrival", Map.of("name", "바다", "lat", 91, "lng", 129)),
                body -> body.put("arrival", Map.of("name", "바다", "lat", 35, "lng", -181)),
                // 자릿수가 지나치게 길면 반올림하는 데 CPU를 오래 씁니다.
                body -> body.put("arrival", Map.of("name", "바다", "lat", new BigDecimal("1e-9000000"), "lng", 129)),
                body -> body.put("arrival", Map.of("name", "바다", "lat", new BigDecimal("0e-9000000"), "lng", 129)),
                body -> body.put("totalDurationSec", -1),
                body -> body.put("travelMode", "BICYCLE"),
                body -> body.put("routePolyline", List.of(List.of(129.0))),
                body -> body.put("routePolyline", List.of(List.of("NaN", 35.1))),
                body -> body.put("routePolyline", List.of(List.of(129.0, "NaN"))),
                body -> body.put("routePolyline", List.of(List.of("Infinity", 35.1))),
                body -> body.put("stops", elevenStops()),
                body -> body.put("stops", List.of(stop("KAKAO", "1", "다른 출처"))),
                body -> body.put("stops", List.of(stop("TMAP", "x".repeat(51), "긴 ID"))),
                body -> body.put("stops", List.of(withLeg(stop("TMAP", "1", "음수 구간"), -5))));

        for (Consumer<Map<String, Object>> change : invalid) {
            assertThatThrownBy(() -> service.create(OWNER, request(change)))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_REQUEST);
        }
        assertThatThrownBy(() -> service.create(OWNER, null)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(courses);
    }

    // ---- 조회 권한 ----

    @Test
    void ownerSeesDepartureTimeAndCanEdit() {
        when(courses.findCourse(COURSE)).thenReturn(Optional.of(row(OWNER)));

        var detail = service.get(OWNER, COURSE);

        assertThat(detail.isEditable()).isTrue();
        assertThat(detail.getDepartureTime()).isEqualTo(LocalDateTime.of(2026, 12, 20, 9, 0));
        assertThat(detail.getRoutePolyline().isArray()).isTrue();
        verify(courses, never()).hasPublicLink(anyLong());
    }

    @Test
    void othersSeePublicCourseWithoutDepartureTime() {
        when(courses.findCourse(COURSE)).thenReturn(Optional.of(row(OWNER)));
        when(courses.hasPublicLink(COURSE)).thenReturn(true);

        for (Long viewer : new Long[] {OTHER, null}) {
            var detail = service.get(viewer, COURSE);
            assertThat(detail.isEditable()).isFalse();
            assertThat(detail.getDepartureTime()).isNull();
        }
    }

    @Test
    void privateOrMissingCourseIsNotFoundForOthers() {
        when(courses.findCourse(COURSE)).thenReturn(Optional.of(row(OWNER)));
        when(courses.hasPublicLink(COURSE)).thenReturn(false);

        assertError(() -> service.get(OTHER, COURSE), ErrorCode.NOT_FOUND);
        assertError(() -> service.get(null, COURSE), ErrorCode.NOT_FOUND);
        assertError(() -> service.get(OWNER, 999L), ErrorCode.NOT_FOUND);
    }

    // ---- 수정·삭제 권한 ----

    @Test
    void updateReplacesStopsForOwner() {
        when(courses.findCourseForUpdate(COURSE)).thenReturn(Optional.of(row(OWNER)));
        when(courses.findCourse(COURSE)).thenReturn(Optional.of(row(OWNER)));

        var detail = service.update(OWNER, COURSE, request(body -> body.put("stops", List.of(stop("TMAP", "1", "새 곳")))));

        verify(courses).updateCourse(eq(COURSE), any());
        verify(courses).deleteStops(COURSE);
        verify(courses).insertStops(eq(COURSE), anyList());
        assertThat(detail.isEditable()).isTrue();
    }

    @Test
    void othersCannotUpdateOrDelete() {
        when(courses.findCourseForUpdate(COURSE)).thenReturn(Optional.of(row(OWNER)));
        when(courses.hasPublicLink(COURSE)).thenReturn(true);
        assertError(() -> service.update(OTHER, COURSE, request(body -> { })), ErrorCode.FORBIDDEN);
        assertError(() -> service.delete(OTHER, COURSE), ErrorCode.FORBIDDEN);

        when(courses.hasPublicLink(COURSE)).thenReturn(false);
        assertError(() -> service.update(OTHER, COURSE, request(body -> { })), ErrorCode.NOT_FOUND);
        assertError(() -> service.delete(OTHER, COURSE), ErrorCode.NOT_FOUND);

        verify(courses, never()).updateCourse(anyLong(), any());
        verify(courses, never()).deleteCourse(anyLong());
    }

    @Test
    void deleteIsBlockedWhileLinkedToPosts() {
        when(courses.findCourseForUpdate(COURSE)).thenReturn(Optional.of(row(OWNER)));
        when(courses.countLinkedPosts(COURSE)).thenReturn(1);

        assertError(() -> service.delete(OWNER, COURSE), ErrorCode.COURSE_IN_USE);
        verify(courses, never()).deleteCourse(anyLong());

        when(courses.countLinkedPosts(COURSE)).thenReturn(0);
        service.delete(OWNER, COURSE);
        verify(courses).deleteCourse(COURSE);
    }

    // ---- 도우미 ----

    private CourseRequest request(Consumer<Map<String, Object>> change) {
        Map<String, Object> body = new java.util.HashMap<>(Map.of(
                "title", "부산 바다 드라이브",
                "departure", Map.of("name", "부산역", "lat", 35.1151, "lng", 129.0415),
                "arrival", Map.of("name", "해운대", "lat", 35.1587, "lng", 129.1604),
                "departureTime", "2026-12-20T09:00:00",
                "stops", List.of(stop("TOUR_API", "126081", "태종대")),
                "totalDistanceM", 31000,
                "totalDurationSec", 4200,
                "routePolyline", List.of(List.of(129.0415, 35.1151), List.of(129.1604, 35.1587))));
        change.accept(body);
        return json.convertValue(body, CourseRequest.class);
    }

    private static Map<String, Object> stop(String source, String id, String name) {
        return new java.util.HashMap<>(Map.of("sourceType", source, "externalPlaceId", id, "placeName", name,
                "lat", 35.05, "lng", 129.08));
    }

    private static Map<String, Object> withLeg(Map<String, Object> stop, int distance) {
        stop.put("legDistanceM", distance);
        return stop;
    }

    private static List<Map<String, Object>> elevenStops() {
        List<Map<String, Object>> stops = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            stops.add(stop("TMAP", "poi-" + i, "장소 " + i));
        }
        return stops;
    }

    private static CourseRow row(long userId) {
        CourseRow row = new CourseRow();
        ReflectionTestUtils.setField(row, "courseId", COURSE);
        ReflectionTestUtils.setField(row, "userId", userId);
        ReflectionTestUtils.setField(row, "title", "부산 바다 드라이브");
        ReflectionTestUtils.setField(row, "departureTime", LocalDateTime.of(2026, 12, 20, 9, 0));
        ReflectionTestUtils.setField(row, "routePolyline", "[[129.0415,35.1151]]");
        return row;
    }

    private static void assertError(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(code);
    }
}
