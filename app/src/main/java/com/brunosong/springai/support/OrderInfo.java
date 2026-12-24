package com.brunosong.springai.support;

import java.time.LocalDate;

/** 주문 MCP 서버가 돌려주는 주문 하나. 받는 사람 연락처까지 들어 있다 */
public record OrderInfo(String orderId, String customerId, String product, int amount,
                        String status, LocalDate orderedAt, LocalDate deliveredAt,
                        String receiver, String phone, String address) {
}
