package com.brunosong.mcpserver;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 19장: 고객지원 에이전트가 쓰는 주문 시스템. 고객 번호가 맞아야 주문이 보인다. */
@Slf4j
@Component
public class SupportOrderMcpService {

    public record Order(String orderId, String customerId, String product, int amount,
                        String status, LocalDate orderedAt, LocalDate deliveredAt,
                        String receiver, String phone, String address) {

        Order withStatus(String newStatus) {
            return new Order(orderId, customerId, product, amount, newStatus,
                    orderedAt, deliveredAt, receiver, phone, address);
        }
    }

    private final Map<String, Order> orders = new ConcurrentHashMap<>();
    private final Map<String, String> refunds = new ConcurrentHashMap<>();   // 요청 번호 → 처리 결과

    public SupportOrderMcpService() {
        // 날짜는 오늘을 기준으로 만든다. 언제 돌려도 "3일 전 배송 완료"가 되게
        LocalDate today = LocalDate.now();
        add(new Order("B101", "C1", "무선 마우스", 39000, "DELIVERED",
                today.minusDays(6), today.minusDays(3), "김민준", "010-1234-5678", "서울 마포구 월드컵로 10"));
        add(new Order("B102", "C1", "기계식 키보드", 129000, "DELIVERED",
                today.minusDays(25), today.minusDays(20), "김민준", "010-1234-5678", "서울 마포구 월드컵로 10"));
        add(new Order("B103", "C1", "27인치 QHD 모니터", 389000, "SHIPPED",
                today.minusDays(1), null, "김민준", "010-1234-5678", "서울 마포구 월드컵로 10"));
        add(new Order("B201", "C2", "울트라북 14", 1590000, "DELIVERED",
                today.minusDays(4), today.minusDays(2), "이서연", "010-2222-3333", "부산 해운대구 센텀로 5"));
    }

    private void add(Order o) {
        orders.put(o.orderId(), o);
    }

    @McpTool(name = "findOrders", description = "고객의 주문 목록을 본다")
    public List<Order> findOrders(@McpToolParam(description = "고객 번호. 예: C1", required = true) String customerId) {
        log.info("[mcp-server] findOrders({})", customerId);
        return orders.values().stream()
                .filter(o -> o.customerId().equals(customerId))
                .sorted(Comparator.comparing(Order::orderId))
                .toList();
    }

    @McpTool(name = "getOrderDetail", description = "고객의 주문 하나를 본다. 그 고객의 주문이 아니면 찾을 수 없다고 답한다")
    public Order getOrderDetail(
            @McpToolParam(description = "고객 번호. 예: C1", required = true) String customerId,
            @McpToolParam(description = "주문 번호. 예: B101", required = true) String orderId) {
        log.info("[mcp-server] getOrderDetail({}, {})", customerId, orderId);
        return owned(customerId, orderId);
    }

    @McpTool(name = "refundOrder", description = "주문을 환불한다. 같은 requestId 로 다시 부르면 처음 결과를 그대로 돌려준다")
    public String refundOrder(
            @McpToolParam(description = "고객 번호", required = true) String customerId,
            @McpToolParam(description = "주문 번호", required = true) String orderId,
            @McpToolParam(description = "환불 요청 번호 (중복 방지 키)", required = true) String requestId) {
        log.info("[mcp-server] refundOrder({}, {}, {})", customerId, orderId, requestId);
        // 같은 요청 번호면 다시 환불하지 않고 처음 결과를 돌려준다 (멱등)
        return refunds.computeIfAbsent(requestId, id -> doRefund(customerId, orderId));
    }

    private String doRefund(String customerId, String orderId) {
        Order o = owned(customerId, orderId);
        if (!"DELIVERED".equals(o.status())) {
            throw new IllegalStateException("환불할 수 없는 상태다: " + o.status());
        }
        if (o.deliveredAt().isBefore(LocalDate.now().minusDays(7))) {
            throw new IllegalStateException("배송 완료 후 7일이 지났다: " + o.deliveredAt());
        }
        orders.put(orderId, o.withStatus("REFUNDED"));
        log.info("[mcp-server] 환불 완료 {} {}원", orderId, o.amount());
        return "환불 완료: %s %d원".formatted(orderId, o.amount());
    }

    /** 없는 주문과 남의 주문을 같은 말로 답한다. 남의 주문 번호가 있는지조차 알려 주지 않는다 */
    private Order owned(String customerId, String orderId) {
        Order o = orders.get(orderId);
        if (o == null || !o.customerId().equals(customerId)) {
            throw new IllegalArgumentException("주문을 찾을 수 없다: " + orderId);
        }
        return o;
    }
}
