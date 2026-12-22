package com.masil.course.support;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;

import com.masil.course.dto.RoutePoint;

/**
 * 걸어갈 때의 방문 순서를 직선거리로 추천합니다. TMAP의 순서 최적화는 자동차 전용이기 때문입니다.
 * 출발지와 도착지를 고정하고 모든 순서 중 합이 가장 짧은 것을 찾습니다. 경유지 10곳이면 계산이 약 10만 번입니다.
 */
public final class StopOrder {
    private static final double EARTH_RADIUS_M = 6_371_000;

    private StopOrder() {
    }

    /** 요청한 경유지의 0부터 시작하는 위치를 방문 순서로 늘어놓은 것입니다. */
    public static List<Integer> shortest(RoutePoint departure, RoutePoint arrival, List<RoutePoint> stops) {
        int count = stops.size();
        if (count == 0) {
            return List.of();
        }
        // best[visited][last]: visited에 든 곳을 모두 들러 last에 있을 때의 가장 짧은 거리입니다.
        double[][] best = new double[1 << count][count];
        int[][] previous = new int[1 << count][count];
        for (double[] row : best) {
            Arrays.fill(row, Double.POSITIVE_INFINITY);
        }
        for (int i = 0; i < count; i++) {
            best[1 << i][i] = distance(departure, stops.get(i));
        }
        for (int visited = 1; visited < 1 << count; visited++) {
            for (int last = 0; last < count; last++) {
                if (Double.isInfinite(best[visited][last])) {
                    continue;
                }
                for (int next = 0; next < count; next++) {
                    int after = visited | 1 << next;
                    double total = best[visited][last] + distance(stops.get(last), stops.get(next));
                    if (after != visited && total < best[after][next]) {
                        best[after][next] = total;
                        previous[after][next] = last;
                    }
                }
            }
        }
        int visited = (1 << count) - 1;
        int last = 0;
        for (int i = 1; i < count; i++) {
            if (best[visited][i] + distance(stops.get(i), arrival)
                    < best[visited][last] + distance(stops.get(last), arrival)) {
                last = i;
            }
        }
        Deque<Integer> order = new ArrayDeque<>();
        while (visited != 0) {
            order.addFirst(last);
            int before = previous[visited][last];
            visited ^= 1 << last;
            last = before;
        }
        return List.copyOf(order);
    }

    /** 두 지점의 직선거리(m)입니다. */
    public static double distance(RoutePoint from, RoutePoint to) {
        double fromLat = Math.toRadians(from.getLat().doubleValue());
        double toLat = Math.toRadians(to.getLat().doubleValue());
        double lat = Math.sin((toLat - fromLat) / 2);
        double lng = Math.sin(Math.toRadians(to.getLng().doubleValue() - from.getLng().doubleValue()) / 2);
        double a = lat * lat + Math.cos(fromLat) * Math.cos(toLat) * lng * lng;
        return 2 * EARTH_RADIUS_M * Math.asin(Math.min(1, Math.sqrt(a)));
    }
}
