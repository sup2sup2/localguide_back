package com.masil.payment.client;

import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Getter;

/** 토스 Payment 객체에서 쓰는 값만 옮긴 것입니다. 시각은 한국 시간입니다. */
@Getter
@Builder
public class TossPayment {
    private final String paymentKey;
    private final String status;
    private final int totalAmount;
    private final String method;
    private final String receiptUrl;
    private final LocalDateTime approvedAt;
    /** 마지막 취소 시각입니다. 취소한 적이 없으면 null입니다. */
    private final LocalDateTime canceledAt;

    public boolean isDone() {
        return "DONE".equals(status);
    }

    public boolean isCanceled() {
        return "CANCELED".equals(status);
    }

    /**
     * 승인까지 갔던 결제입니다. 결제 전(READY·IN_PROGRESS)이거나 실패·만료(ABORTED·EXPIRED)면 돈이 나가지 않았습니다.
     * 가상계좌(WAITING_FOR_DEPOSIT)는 받지 않지만, 나중에 입금될 수 있어 취소해야 하므로 여기에 넣습니다.
     */
    public boolean isApproved() {
        return switch (status) {
            case "DONE", "CANCELED", "PARTIAL_CANCELED", "WAITING_FOR_DEPOSIT" -> true;
            default -> false;
        };
    }
}
