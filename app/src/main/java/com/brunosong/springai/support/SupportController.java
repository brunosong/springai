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
    private final ChatClient gemini;
    private final ChatClient ollama;

    public SupportController(OrderClient orders, SupportAgent agent,
                             @Qualifier("geminiChatClient") ChatClient gemini,
                             @Qualifier("ollamaChatClient") ChatClient ollama) {
        this.orders = orders;
        this.agent = agent;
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

    // ---------- 실습 2: 상담 ----------
    @GetMapping("/chat")
    public Map<String, Object> chat(@RequestHeader("X-Customer-Id") String customerId,
                                    @RequestParam String q,
                                    @RequestParam(defaultValue = "ollama") String model) {
        String answer = agent.chat(pick(model), customerId, q);
        return Map.of("customer", customerId, "answer", answer == null ? "" : answer);
    }
}
