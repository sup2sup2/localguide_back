package com.masil.content.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** TourAPI 목록 한 페이지입니다. totalCount는 조건에 맞는 전체 건수입니다. */
@Getter
@AllArgsConstructor
public class TourApiPage {
    private final int totalCount;
    private final List<TourApiItem> items;
}
