package com.masil.verification.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 현지인 인증 요청입니다. 좌표는 대한민국 대략 범위(위도 33~39, 경도 124~132)만 받습니다.
 * 좌표는 TMAP 역지오코딩에만 쓰고 저장·로그에 남기지 않습니다.
 */
@Getter
@NoArgsConstructor
public class LocalVerificationRequest {
    @NotNull
    @DecimalMin("33.0")
    @DecimalMax("39.0")
    private BigDecimal lat;

    @NotNull
    @DecimalMin("124.0")
    @DecimalMax("132.0")
    private BigDecimal lng;

    /** 시/군/구 5자리 코드입니다. */
    @NotNull
    @Pattern(regexp = "\\d{5}")
    private String regionCode;
}
