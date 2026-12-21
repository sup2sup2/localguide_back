package com.masil.payment.service;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** REFUNDING으로 바꾼 결제입니다. 커밋된 뒤에 토스 취소를 요청합니다. */
@Getter
@AllArgsConstructor
class RefundEvent {
    private final List<Long> paymentIds;
}
