package com.masil.payment.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.masil.global.web.ApiResponse;
import com.masil.payment.dto.PaymentConfirmRequest;
import com.masil.payment.dto.PaymentOrderRequest;
import com.masil.payment.dto.PaymentOrderResponse;
import com.masil.payment.dto.PaymentResponse;
import com.masil.payment.service.PaymentService;

import lombok.RequiredArgsConstructor;

/** 가이드 모집 참가비 결제입니다. 내 결제 내역은 GET /api/v1/users/me/payments입니다. */
@RestController
@RequestMapping("/api/v1/payments")
@RequiredArgsConstructor
public class PaymentController {
    private final PaymentService paymentService;

    /** 승인된 내 신청의 주문을 만들고 결제창에 넘길 값을 돌려줍니다. */
    @PostMapping
    public ApiResponse<PaymentOrderResponse> openOrder(@AuthenticationPrincipal Jwt jwt,
                                                       @RequestBody PaymentOrderRequest request) {
        return ApiResponse.ok(paymentService.openOrder(userId(jwt), request));
    }

    /** 결제창이 끝난 뒤 successUrl로 받은 값을 그대로 보냅니다. 같은 요청을 여러 번 보내도 한 번만 결제됩니다. */
    @PostMapping("/confirm")
    public ApiResponse<PaymentResponse> confirm(@AuthenticationPrincipal Jwt jwt,
                                                @RequestBody PaymentConfirmRequest request) {
        return ApiResponse.ok(paymentService.confirm(userId(jwt), request));
    }

    private static long userId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
