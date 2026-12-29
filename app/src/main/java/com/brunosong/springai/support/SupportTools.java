package com.brunosong.springai.support;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.time.LocalDate;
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
    private final ApprovalQueue approvals;
    private final String conversationId;

    private final Set<String> seenPolicies = ConcurrentHashMap.newKeySet();     // searchPolicy 가 보여 준 조항
    private final Set<String> openedRequests = ConcurrentHashMap.newKeySet();   // 이번 질문에서 접수한 신청
    private final Set<String> seenRequests = ConcurrentHashMap.newKeySet();     // 있는 걸 확인한 신청
    private final Set<String> seenRefunds = ConcurrentHashMap.newKeySet();      // 환불이 끝난 걸 확인한 주문

    public SupportTools(String customerId, OrderClient orders, PolicyStore policy,
                        ApprovalQueue approvals, String conversationId) {
        this.customerId = customerId;
        this.orders = orders;
        this.policy = policy;
        this.approvals = approvals;
        this.conversationId = conversationId;
    }

    public Set<String> seenPolicies() { return Set.copyOf(seenPolicies); }
    public Set<String> openedRequests() { return Set.copyOf(openedRequests); }
    public Set<String> seenRequests() { return Set.copyOf(seenRequests); }
    public Set<String> seenRefunds() { return Set.copyOf(seenRefunds); }

    @Tool(description = "지금 상담 중인 고객의 주문 목록을 본다")
    public String myOrders() {
        log.info("[tool] myOrders() 고객={}", customerId);

        List<OrderInfo> list = orders.findOrders(customerId);
        if (list.isEmpty()) return "주문이 없다.";
        list.forEach(this::noteRefund);
        return list.stream().map(SupportTools::line).collect(Collectors.joining("\n"));
    }

    @Tool(description = "지금 상담 중인 고객의 주문 하나를 자세히 본다")
    public String orderDetail(@ToolParam(description = "주문 번호. 예: B101") String orderId) {
        log.info("[tool] orderDetail({}) 고객={}", orderId, customerId);
        return orders.getOrder(customerId, orderId)
                .map(o -> {
                    noteRefund(o);
                    String problem = RefundRule.problem(o, LocalDate.now());
                    return line(o) + "\n환불 신청: " + (problem == null ? "받을 수 있다" : "받을 수 없다. " + problem);
                })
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

    @Tool(description = "환불을 신청한다. 환불을 실행하지는 않는다. 상담원이 승인해야 환불된다. 고객이 사유를 말한 뒤에만 부른다")
    public String requestRefund(@ToolParam(description = "주문 번호. 예: B101") String orderId,
                                @ToolParam(description = "고객이 직접 말한 환불 사유") String reason) {
        log.info("[tool] requestRefund({}, {}) 고객={}", orderId, reason, customerId);
        OrderInfo o = orders.getOrder(customerId, orderId).orElse(null);
        if (o == null) return "신청하지 않았다: 이 고객의 주문 중에 " + orderId + " 는 없다.";
        if (reason == null || reason.isBlank()) return "신청하지 않았다: 사유가 없다. 고객에게 사유를 물어라.";

        noteRefund(o);

        String problem = RefundRule.problem(o, LocalDate.now());
        if (problem != null) return "신청하지 않았다: " + problem;

        ApprovalQueue.RefundRequest r = approvals.open(o, reason, conversationId);
        openedRequests.add(r.id());
        seenRequests.add(r.id());
        return "신청을 접수했다: %s | %s | %s. 아직 환불된 것이 아니다. 상담원이 승인해야 환불된다."
                .formatted(r.id(), r.orderId(), r.status().label);
    }

    @Tool(description = "지금 상담 중인 고객의 환불 신청이 어떻게 됐는지 본다")
    public String refundStatus() {
        List<ApprovalQueue.RefundRequest> list = approvals.of(customerId);
        log.info("[tool] refundStatus() 고객={} → {}", customerId, list.stream().map(r -> r.id() + " " + r.status()).toList());
        if (list.isEmpty()) return "환불 신청이 없다.";
        list.forEach(r -> seenRequests.add(r.id()));
        list.stream().filter(r -> r.status() == ApprovalQueue.Status.REFUNDED).forEach(r -> seenRefunds.add(r.orderId()));
        return list.stream()
                .map(r -> "%s | %s %s | %,d원 | %s".formatted(r.id(), r.orderId(), r.product(), r.amount(), r.status().label))
                .collect(Collectors.joining("\n"));
    }

    /** 모델에게는 필요한 칸만 보여 준다. 받는 사람 이름·전화·주소는 뺀다 */
    static String line(OrderInfo o) {
        return "%s | %s | %,d원 | %s | 주문일 %s%s".formatted(
                o.orderId(), o.product(), o.amount(), StatusName.of(o.status()), o.orderedAt(),
                o.deliveredAt() == null ? "" : " | 배송 완료일 " + o.deliveredAt());
    }

    private void noteRefund(OrderInfo o) {
        if ("REFUNDED".equals(o.status())) seenRefunds.add(o.orderId());
    }
}
