package com.brunosong.springai.support;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** 환불 신청을 받을 수 있나. 날짜 계산은 모델이 아니라 여기서 한다 */
public final class RefundRule {

    static final int DAYS = 7;

    private RefundRule() {
    }

    /** 받을 수 있으면 null, 아니면 이유 */
    public static String problem(OrderInfo o, LocalDate today) {
        if (!"DELIVERED".equals(o.status())) {
            return "배송 완료된 주문만 신청할 수 있다 (지금 " + StatusName.of(o.status()) + ")";
        }
        long days = ChronoUnit.DAYS.between(o.deliveredAt(), today);
        if (days > DAYS) {
            return "배송 완료 후 " + days + "일이 지났다 (기한 " + DAYS + "일)";
        }
        return null;
    }
}
