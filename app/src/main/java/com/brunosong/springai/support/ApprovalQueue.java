package com.brunosong.springai.support;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
public class ApprovalQueue {

    public enum Status {
        PENDING("상담원 승인 대기"),
        APPROVING("처리 중"),
        REFUNDED("환불완료"),
        REJECTED("거절됨"), FAILED("환불 실패");

        final String label;

        Status(String label) {
            this.label = label;
        }

        boolean open() {
            return this == PENDING || this == APPROVING;
        }
    }

    public record RefundRequest(String id, String customerId, String orderId, String product, int amount,
                                String reason, String conversationId, Status status, String note) {

        RefundRequest with(Status s, String n) {
            return new RefundRequest(id, customerId, orderId, product, amount, reason, conversationId, s, n);
        }
    }

    private final OrderClient orders;
    private final Map<String, RefundRequest> requests = new LinkedHashMap<>();
    private final String run = UUID.randomUUID().toString().substring(0, 8);   // 앱을 다시 띄워도 RF-1 이 겹치지 않게
    private int seq = 0;

    public ApprovalQueue(OrderClient orders) {
        this.orders = orders;
    }

    /** 신청을 만든다. 같은 주문의 신청이 아직 열려 있으면 새로 만들지 않고 그걸 돌려준다 */
    public synchronized RefundRequest open(OrderInfo o, String reason, String conversationId) {
        for (RefundRequest r : requests.values()) {
            if (r.orderId().equals(o.orderId()) && r.status().open()) return r;
        }
        RefundRequest r = new RefundRequest("RF-" + (++seq), o.customerId(), o.orderId(), o.product(), o.amount(),
                reason, conversationId, Status.PENDING, "");
        requests.put(r.id(), r);
        log.info("[approval] 신청 {} {} {}원 사유={}", r.id(), r.orderId(), r.amount(), reason);
        return r;
    }

    public synchronized List<RefundRequest> all() {
        return List.copyOf(requests.values());
    }

    public synchronized List<RefundRequest> of(String customerId) {
        return requests.values().stream().filter(r -> r.customerId().equals(customerId)).toList();
    }

    /** 상담원이 승인. 서버 호출은 잠금 밖에서 한다 */
    public RefundRequest approve(String id) {
        RefundRequest r;
        synchronized (this) {
            r = find(id);
            if (!r.status().open()) return r;                     // 이미 끝난 신청은 그대로
            requests.put(id, r.with(Status.APPROVING, ""));
        }
        try {
            String result = orders.refund(r.customerId(), r.orderId(), run + ":" + id);
            return finish(id, Status.REFUNDED, result);
        } catch (OrderClient.OrderException e) {                  // 서버가 "안 된다"고 답했다
            return finish(id, Status.FAILED, e.getMessage());
        } catch (RuntimeException e) {                            // 됐는지 안 됐는지 모른다 → APPROVING 으로 둔다
            log.warn("[approval] {} 결과를 모른다: {}", id, e.getMessage());
            return note(id, "결과를 확인하지 못했다. 승인을 다시 누른다");
        }
    }

    /** 상담원이 거절. 이미 서버에 보낸 신청(APPROVING)은 거절할 수 없다 */
    public synchronized RefundRequest reject(String id, String why) {
        RefundRequest r = find(id);
        if (r.status() != Status.PENDING) return r;
        return finish(id, Status.REJECTED, why);
    }

    private synchronized RefundRequest finish(String id, Status status, String note) {
        RefundRequest now = find(id);
        if (!now.status().open()) return now;                     // 다른 승인이 먼저 끝냈다
        RefundRequest done = now.with(status, note);
        requests.put(id, done);
        log.info("[approval] {} → {} {}", id, status, note);
        return done;
    }

    private synchronized RefundRequest note(String id, String note) {
        RefundRequest now = find(id);
        if (now.status().open()) requests.put(id, now.with(now.status(), note));
        return find(id);
    }

    private RefundRequest find(String id) {
        RefundRequest r = requests.get(id);
        if (r == null) throw new IllegalArgumentException("신청을 찾을 수 없다: " + id);
        return r;
    }

}
