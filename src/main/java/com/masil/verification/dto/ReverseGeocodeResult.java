package com.masil.verification.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * TMAP 역지오코딩 결과 중 지역을 찾는 데 쓰는 값입니다. 좌표는 담지 않습니다.
 * 값이 없으면 빈 문자열입니다.
 */
@Getter
@AllArgsConstructor
public class ReverseGeocodeResult {
    /** 시/도 이름 (TMAP city_do) */
    private final String sidoName;
    /** 시/군/구 이름 (TMAP gu_gun) */
    private final String sigunguName;
    /** 법정동 코드 10자리 (TMAP legalDongCode) */
    private final String legalDongCode;
    /** 전체 주소의 첫 주소 (TMAP fullAddress를 쉼표로 나눈 첫 값) */
    private final String address;
}
