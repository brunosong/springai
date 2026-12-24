package com.brunosong.springai.support;

public final class StatusName {

    private StatusName() {
    }

    public static String of(String code) {
        return switch (code) {
            case "PAID" -> "결제 완료";
            case "SHIPPED" -> "배송 중";
            case "DELIVERED" -> "배송 완료";
            case "REFUNDED" -> "환불 완료";
            default -> code;
        };
    }
}
