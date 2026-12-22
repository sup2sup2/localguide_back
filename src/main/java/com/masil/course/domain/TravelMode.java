package com.masil.course.domain;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

/** 코스의 이동 수단입니다. 경로 조회와 순서 추천도 이 값에 따라 달라집니다. */
public enum TravelMode {
    CAR, WALK;

    /** 이동 수단을 보내지 않던 기존 요청은 자동차로 봅니다. 모르는 값은 400입니다. */
    public static TravelMode from(String value) {
        if (value == null) {
            return CAR;
        }
        for (TravelMode mode : values()) {
            if (mode.name().equals(value)) {
                return mode;
            }
        }
        throw new BusinessException(ErrorCode.INVALID_REQUEST);
    }
}
