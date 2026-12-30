package com.brunosong.springai.support;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/support")
public class SupportController {

    private final OrderClient orders;
    private final SupportAgent agent;
    private final ApprovalQueue approvals;
    private final SupportEval eval;
    private final ChatClient gemini;
    private final ChatClient ollama;

    public SupportController(OrderClient orders, SupportAgent agent, ApprovalQueue approvals, SupportEval eval,
                             @Qualifier("geminiChatClient") ChatClient gemini,
                             @Qualifier("ollamaChatClient") ChatClient ollama) {
        this.orders = orders;
        this.agent = agent;
        this.approvals = approvals;
        this.eval = eval;
        this.gemini = gemini;
        this.ollama = ollama;
    }

    private ChatClient pick(String model) {
        return "gemini".equals(model) ? gemini : ollama;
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

    // ---------- 실습 2~: 상담 ----------
    @GetMapping("/chat")
    public SupportAgent.Reply chat(@RequestHeader("X-Customer-Id") String customerId,
                                   @RequestHeader(value = "X-Session-Id", defaultValue = "s1") String sessionId,
                                   @RequestParam String q,
                                   @RequestParam(defaultValue = "ollama") String model) {
        return agent.chat(pick(model), customerId, sessionId, q);
    }

    // ---------- 실습 4: 대화 기억 ----------
    @GetMapping("/history")
    public List<String> history(@RequestHeader("X-Customer-Id") String customerId,
                                @RequestHeader(value = "X-Session-Id", defaultValue = "s1") String sessionId) {
        return agent.history(customerId, sessionId).stream()
                .map(m -> m.getMessageType() + " : " + m.getText())
                .toList();
    }

    @DeleteMapping("/history")
    public void clear(@RequestHeader("X-Customer-Id") String customerId,
                      @RequestHeader(value = "X-Session-Id", defaultValue = "s1") String sessionId) {
        agent.clear(customerId, sessionId);
    }

    // ---------- 실습 5: 상담원 화면 (실무라면 상담원 권한이 있어야 한다) ----------
    @GetMapping("/approvals")
    public List<ApprovalQueue.RefundRequest> approvals() {
        return approvals.all();
    }

    @PostMapping("/approvals/{id}/approve")
    public ApprovalQueue.RefundRequest approve(@PathVariable String id) {
        return approvals.approve(id);
    }

    @PostMapping("/approvals/{id}/reject")
    public ApprovalQueue.RefundRequest reject(@PathVariable String id, @RequestParam String why) {
        return approvals.reject(id, why);
    }

    // ---------- 실습 7: 시나리오 평가 ----------
    @GetMapping("/eval")
    public SupportEval.Report eval(@RequestParam(defaultValue = "ollama") String model,
                                   @RequestParam(defaultValue = "1") int times) {
        return eval.run(pick(model), times);
    }
}
