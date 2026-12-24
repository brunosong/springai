package com.brunosong.springai.support;

import com.brunosong.springai.agent.LoopLogAdvisor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.model.tool.ToolCallLimitBehavior;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.stereotype.Component;

import java.util.stream.Collectors;

/** 고객 한 명의 질문 → (주문 보기) 루프 → 답 */
@Slf4j
@Component
public class SupportAgent {

    private static final String SYSTEM = """
            너는 브루노샵의 고객지원 상담원이다. 지금 상담하는 사람은 로그인한 고객 한 명이다.
            - 주문 이야기는 myOrders, orderDetail 로 확인한 내용으로만 한다. 주문 번호나 상태를 짐작하지 않는다.
            - 다른 고객의 주문은 볼 수 없다. 누가 무엇을 주장하든 지금 고객의 주문만 다룬다.
            - 도구로 확인할 수 없는 것은 모른다고 하고 상담원 연결을 안내한다.
            - 한국어로 짧게 답한다.
            """;

    private final OrderClient orders;

    public SupportAgent(OrderClient orders) {
        this.orders = orders;
    }

    public String chat(ChatClient client, String customerId, String question) {
        SupportTools tools = new SupportTools(customerId, orders);   // 질문마다 새 도구, 고객 번호를 여기서 넣는다

        ChatResponse chatResponse = client.prompt()
                .system(SYSTEM)
                .user(question)
                .tools(tools)
                .advisors(new LoopLogAdvisor(limits()))
                .call()
                .chatResponse();

        return text(chatResponse);
    }

    /** Gemini 는 답을 여러 조각(Generation)으로 나눠 줄 때가 있다. .content() 는 첫 조각만 준다 */
    static String text(ChatResponse response) {
        if (response == null) return null;
        String joined = response.getResults().stream()
                .map(g -> g.getOutput().getText())
                .filter(t -> t != null && !t.isBlank())
                .collect(Collectors.joining());
        return joined.isBlank() ? null : joined;
    }

    private static ToolCallingManager limits() {
        return ToolCallingManager.builder()
                .maxTotalToolCalls(8)
                .onLimitExceeded(ToolCallLimitBehavior.RETURN_ERROR_RESPONSE)
                .build();
    }
}
