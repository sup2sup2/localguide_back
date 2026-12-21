package com.masil.verification.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 인증 대상이 되는 시/군/구(regions level 2) 한 행입니다. */
@Getter
@NoArgsConstructor
public class VerificationRegion {
    private String regionCode;
    private String sidoCode;
    private String sidoName;
    private String sigunguName;
}
