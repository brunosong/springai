package com.brunosong.springai.support;

import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/support")
public class SupportController {

    private final OrderClient orders;

    public SupportController(OrderClient orders) {
        this.orders = orders;
    }

    // ---------- 실습 1: 주문 MCP 서버를 코드가 부른다 (모델 없음) ----------
    @GetMapping("/orders")
    public List<OrderInfo> orders(@RequestHeader("X-Customer-Id") String customerId) {
        return orders.findOrders(customerId);
    }

    @GetMapping("/orders/{orderId}")
    public Object order(@RequestHeader("X-Customer-Id") String customerId, @PathVariable String orderId) {
        return orders.getOrder(customerId, orderId)
                .<Object>map(o -> o)
                .orElse(Map.of("message", "주문을 찾을 수 없다: " + orderId));
    }
}
