package com.masil.payment.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 토스 결제창을 여는 데 필요한 값입니다. clientKey는 브라우저에 공개되는 키입니다. */
@Getter
@AllArgsConstructor
public class PaymentOrderResponse {
    private final String orderId;
    private final String orderName;
    private final int amount;
    private final String clientKey;
}
