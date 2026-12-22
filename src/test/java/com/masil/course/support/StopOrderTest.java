package com.masil.course.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

import com.masil.course.dto.RoutePoint;

class StopOrderTest {
    private static final RoutePoint START = point(37.50, 127.00);
    private static final RoutePoint END = point(37.60, 127.00);

    @Test
    void visitsStopsAlongTheWay() {
        // 북쪽으로 가는 길에 흩어진 곳을 뒤섞어 보냅니다.
        List<RoutePoint> stops = List.of(point(37.58, 127), point(37.52, 127), point(37.56, 127), point(37.54, 127));
        assertThat(StopOrder.shortest(START, END, stops)).containsExactly(1, 3, 2, 0);
        assertThat(StopOrder.shortest(END, START, stops)).containsExactly(0, 2, 3, 1);
    }

    @Test
    void returnsEveryStopOnceEvenIfTheyAreTheSamePlace() {
        assertThat(StopOrder.shortest(START, END, List.of())).isEmpty();
        assertThat(StopOrder.shortest(START, END, List.of(START))).containsExactly(0);
        assertThat(StopOrder.shortest(START, START, List.of(END, END, END))).containsExactlyInAnyOrder(0, 1, 2);
    }

    /** 모든 순서를 직접 세어 본 가장 짧은 거리와 같아야 합니다. */
    @Test
    void isAsShortAsTryingEveryOrder() {
        Random random = new Random(20261222);
        for (int round = 0; round < 50; round++) {
            List<RoutePoint> stops = new ArrayList<>();
            for (int i = 0; i < 2 + round % 5; i++) {
                stops.add(point(37.4 + random.nextDouble() / 5, 126.9 + random.nextDouble() / 5));
            }
            List<Integer> order = StopOrder.shortest(START, END, stops);
            assertThat(length(order.stream().map(stops::get).toList()))
                    .isCloseTo(shortestByTrying(new ArrayList<>(), stops), within(0.001));
        }
    }

    @Test
    void distanceIsInMeters() {
        // 위도 1도는 약 111.2km입니다.
        assertThat(StopOrder.distance(point(37, 127), point(38, 127))).isCloseTo(111_195, within(10.0));
        assertThat(StopOrder.distance(START, START)).isZero();
    }

    private static double shortestByTrying(List<RoutePoint> visited, List<RoutePoint> left) {
        if (left.isEmpty()) {
            return length(visited);
        }
        double best = Double.POSITIVE_INFINITY;
        for (int i = 0; i < left.size(); i++) {
            List<RoutePoint> nextVisited = new ArrayList<>(visited);
            List<RoutePoint> nextLeft = new ArrayList<>(left);
            nextVisited.add(nextLeft.remove(i));
            best = Math.min(best, shortestByTrying(nextVisited, nextLeft));
        }
        return best;
    }

    private static double length(List<RoutePoint> stops) {
        double total = 0;
        RoutePoint from = START;
        for (RoutePoint stop : stops) {
            total += StopOrder.distance(from, stop);
            from = stop;
        }
        return total + StopOrder.distance(from, END);
    }

    private static RoutePoint point(double lat, double lng) {
        return new RoutePoint(BigDecimal.valueOf(lat), BigDecimal.valueOf(lng));
    }
}
