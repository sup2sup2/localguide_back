package com.masil.payment.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 결제창이 끝나고 successUrl에 붙어 온 값 그대로입니다. */
@Getter
@NoArgsConstructor
public class PaymentConfirmRequest {
    private String paymentKey;
    private String orderId;
    private Integer amount;
}
