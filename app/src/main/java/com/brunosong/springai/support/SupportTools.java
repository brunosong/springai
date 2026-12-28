package com.brunosong.springai.support;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/** 고객 한 명, 질문 하나를 위한 도구. 고객 번호는 모델이 아니라 코드가 넣는다 */
@Slf4j
public class SupportTools {

    private final String customerId;
    private final OrderClient orders;
    private final PolicyStore policy;

    private final Set<String> seenPolicies = ConcurrentHashMap.newKeySet();     // searchPolicy 가 보여 준 조항

    public SupportTools(String customerId, OrderClient orders, PolicyStore policy) {
        this.customerId = customerId;
        this.orders = orders;
        this.policy = policy;
    }

    public Set<String> seenPolicies() { return Set.copyOf(seenPolicies); }

    @Tool(description = "지금 상담 중인 고객의 주문 목록을 본다")
    public String myOrders() {
        log.info("[tool] myOrders() 고객={}", customerId);

        List<OrderInfo> list = orders.findOrders(customerId);
        if (list.isEmpty()) return "주문이 없다.";

        return list.stream().map(SupportTools::line).collect(Collectors.joining("\n"));
    }

    @Tool(description = "지금 상담 중인 고객의 주문 하나를 자세히 본다")
    public String orderDetail(@ToolParam(description = "주문 번호. 예: B101") String orderId) {
        log.info("[tool] orderDetail({}) 고객={}", orderId, customerId);
        return orders.getOrder(customerId, orderId)
                .map(SupportTools::line)
                .orElse("이 고객의 주문 중에 " + orderId + " 는 없다.");
    }

    @Tool(description = "환불·배송·교환·개인정보 규정을 찾는다. 규정을 말하기 전에 꼭 부른다")
    public String searchPolicy(@ToolParam(description = "찾을 내용. 예: 반품 배송비") String query) {
        List<PolicyStore.Section> found = policy.search(query);
        log.info("[tool] searchPolicy({}) → {}", query, found.stream().map(PolicyStore.Section::id).toList());
        found.forEach(s -> seenPolicies.add(s.id()));
        return found.stream()
                .map(s -> "[%s] %s\n%s".formatted(s.id(), s.title(), s.text()))
                .collect(Collectors.joining("\n\n"));
    }

    /** 모델에게는 필요한 칸만 보여 준다. 받는 사람 이름·전화·주소는 뺀다 */
    static String line(OrderInfo o) {
        return "%s | %s | %,d원 | %s | 주문일 %s%s".formatted(
                o.orderId(), o.product(), o.amount(), StatusName.of(o.status()), o.orderedAt(),
                o.deliveredAt() == null ? "" : " | 배송 완료일 " + o.deliveredAt());
    }
}
