package com.masil.payment.client;

import lombok.Getter;

/** 토스가 요청을 받고 거절했습니다(4xx). 연결 실패나 5xx처럼 결과를 모르는 경우에는 쓰지 않습니다. */
@Getter
public class TossRejectedException extends RuntimeException {
    /** 토스 오류 코드입니다(예: REJECT_CARD_COMPANY). */
    private final String code;
    private final int httpStatus;

    public TossRejectedException(int httpStatus, String code) {
        super(code);
        this.httpStatus = httpStatus;
        this.code = code;
    }

    /** 같은 결제의 다른 요청을 토스가 처리하고 있어 결과가 아직 정해지지 않았습니다. */
    public boolean isProcessing() {
        return "ALREADY_PROCESSING_REQUEST".equals(code);
    }
}
