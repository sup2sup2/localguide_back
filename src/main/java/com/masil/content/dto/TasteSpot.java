package com.masil.content.dto;

import java.math.BigDecimal;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 회원이 담은 장소와 맞춰 볼 관광지입니다. */
@Getter
@NoArgsConstructor
public class TasteSpot {
    private String contentId;
    private Integer contentTypeId;
    private String regionCode;
    private String title;
    private BigDecimal mapx;
    private BigDecimal mapy;
    private String overview;
}
