package com.masil.course.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.List;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.masil.course.client.TmapClient;
import com.masil.course.dto.CourseLegResponse;
import com.masil.course.dto.CourseOptimizeResponse;
import com.masil.course.dto.CourseRouteRequest;
import com.masil.course.dto.CourseRouteResponse;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import tools.jackson.databind.json.JsonMapper;

class CourseRouteServiceTest {
    private static final String A = "{\"lat\":35.1532,\"lng\":129.1187}";
    private static final String B = "{\"lat\":35.0517,\"lng\":129.0847}";
    private static final CourseRouteResponse ROUTE = new CourseRouteResponse(10, 20,
            List.of(new CourseLegResponse(10, 20)), new double[][] {{129, 35}});
    private final JsonMapper json = JsonMapper.builder().build();
    private TmapClient tmap;
    private CourseRouteService service;

    @BeforeEach
    void setUp() {
        tmap = mock(TmapClient.class);
        service = new CourseRouteService(tmap);
        when(tmap.route(any(), any(), any(), any())).thenReturn(ROUTE);
        when(tmap.optimize(any(), any(), any(), any())).thenReturn(new CourseOptimizeResponse(List.of(1, 0), ROUTE));
    }

    @Test
    void sameRouteRequestCallsTmapOnce() {
        service.route(request("09:00:00", A, B));
        // 초와 좌표 표기(35.1532 = 35.15320)가 달라도 같은 요청입니다.
        service.route(request("09:00:30", "{\"lat\":35.15320,\"lng\":129.1187}", B));
        verify(tmap, times(1)).route(any(), any(), any(), any());

        service.route(request("09:00:00", B, A));
        service.route(request("10:00:00", A, B));
        service.route(request("09:00:00"));
        verify(tmap, times(4)).route(any(), any(), any(), any());
    }

    @Test
    void applyingRecommendedOrderDoesNotCallTmapAgain() {
        assertThat(service.optimize(request("09:00:00", A, B)).getStopOrder()).containsExactly(1, 0);
        service.optimize(request("09:00:00", A, B));
        verify(tmap, times(1)).optimize(any(), any(), any(), any());

        assertThat(service.route(request("09:00:00", B, A))).isSameAs(ROUTE);
        verify(tmap, never()).route(any(), any(), any(), any());
    }

    @Test
    void failuresAreNotCached() {
        when(tmap.route(any(), any(), any(), any()))
                .thenThrow(new BusinessException(ErrorCode.TMAP_UNAVAILABLE)).thenReturn(ROUTE);
        assertCode(() -> service.route(request("09:00:00", A)), ErrorCode.TMAP_UNAVAILABLE);
        assertThat(service.route(request("09:00:00", A))).isSameAs(ROUTE);
    }

    @Test
    void invalidRequestsDoNotReachTmap() {
        String[] eleven = new String[11];
        Arrays.fill(eleven, A);
        assertCode(() -> service.route(request("09:00:00", eleven)), ErrorCode.INVALID_REQUEST);
        assertCode(() -> service.route(request("09:00:00", "null")), ErrorCode.INVALID_REQUEST);
        assertCode(() -> service.route(request("09:00:00", "{\"lat\":91,\"lng\":129}")), ErrorCode.INVALID_REQUEST);
        assertCode(() -> service.route(json.readValue("{}", CourseRouteRequest.class)), ErrorCode.INVALID_REQUEST);
        assertCode(() -> service.optimize(request("09:00:00", A)), ErrorCode.INVALID_REQUEST);

        assertCode(() -> service.searchPlaces("  ", 1), ErrorCode.INVALID_REQUEST);
        assertCode(() -> service.searchPlaces("가".repeat(101), 1), ErrorCode.KEYWORD_TOO_LONG);
        assertCode(() -> service.searchPlaces("카페", 0), ErrorCode.INVALID_PAGE_REQUEST);
        assertCode(() -> service.searchPlaces("카페", 201), ErrorCode.INVALID_PAGE_REQUEST);
        verifyNoInteractions(tmap);
    }

    private CourseRouteRequest request(String time, String... stops) {
        return json.readValue("""
                {"title":"저장 요청을 그대로 보내도 됩니다","departure":{"name":"부산역","lat":35.1151,"lng":129.0415},
                 "arrival":{"name":"해운대","lat":35.1587,"lng":129.1604},
                 "departureTime":"2026-12-20T%s","stops":[%s]}
                """.formatted(time, String.join(",", stops)), CourseRouteRequest.class);
    }

    private static void assertCode(ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(code));
    }
}
