package com.masil.content.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 관광공사가 준 이용 정보입니다. 같은 모양의 JSON으로 tour_spots.usage_info에 저장합니다. */
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class TourSpotUsage {
    /** 축제 시작일(yyyy-MM-dd)입니다. 축제가 아니면 null입니다. */
    private String startDate;
    private String endDate;
    /** 화면에 보일 순서대로 담습니다. 없으면 빈 목록입니다. */
    private List<Item> items;

    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Item {
        private String label;
        /** 여러 줄일 수 있습니다. HTML은 없습니다. */
        private String value;
    }
}
