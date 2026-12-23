package com.masil.payment.client;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import lombok.Getter;

/** 토스가 오류로 답해 결과를 알 수 없습니다(5xx, 401, 429). 다른 PAYMENT_UNAVAILABLE처럼 다루고, 로그에 남길 값만 더 있습니다. */
@Getter
public class TossUnavailableException extends BusinessException {
    /** 토스 오류 코드입니다. 읽지 못했으면 UNKNOWN입니다. */
    private final String code;
    private final int httpStatus;

    public TossUnavailableException(int httpStatus, String code) {
        super(ErrorCode.PAYMENT_UNAVAILABLE);
        this.httpStatus = httpStatus;
        this.code = code;
    }
}
