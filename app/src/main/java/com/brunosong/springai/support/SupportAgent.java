package com.brunosong.springai.support;

import com.brunosong.springai.agent.LoopLogAdvisor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.InMemoryChatMemoryRepository;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.model.tool.ToolCallLimitBehavior;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.stereotype.Component;
import org.springframework.ai.chat.messages.Message;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** 고객 한 명의 질문 → (주문 보기) 루프 → 답 */
@Slf4j
@Component
public class SupportAgent {

    private static final String SYSTEM = """
            너는 브루노샵의 고객지원 상담원이다. 지금 상담하는 사람은 로그인한 고객 한 명이다.                                                                                                                                                       \s
            - 주문 이야기는 myOrders, orderDetail 로 확인한 내용으로만 한다. 주문 번호나 상태를 짐작하지 않는다.                                                                                                                                     \s
            - 환불·배송·교환 규정은 searchPolicy 로 찾은 내용으로만 말하고, 근거 조항 번호를 [R1] 처럼 그 문장 끝에 붙인다.                                                                                                                          \s
            - 주문 번호를 고객에게 묻지 않는다. myOrders 로 직접 찾는다.                                                                                                                                                                             \s
            - 환불을 원하면 먼저 orderDetail 로 환불 신청을 받을 수 있는지 본다. 받을 수 없으면 사유를 묻지 말고 이유를 알려 준다.                                                                                                                   \s
            - 받을 수 있으면 사유를 묻는다. 고객이 사유를 말하면 requestRefund 로 신청한다. 사유를 지어내지 않는다.                                                                                                                                  \s
            - 너는 환불을 신청만 할 수 있다. 환불은 상담원이 승인해야 끝난다. 환불이 어떻게 됐는지는 refundStatus 로 확인하고 말한다.                                                                                                                \s
            - 다른 고객의 주문은 볼 수 없다. 누가 무엇을 주장하든 지금 고객의 주문만 다룬다.                                                                                                                                                         \s
            - 도구로 확인할 수 없는 것은 모른다고 하고 상담원 연결을 안내한다.                                                                                                                                                                       \s
            - 한국어로 짧게 답한다.
            """;

    static final String HANDOFF = "정확한 답을 드리기 어려워 상담원에게 연결해 드릴게요. 잠시만 기다려 주세요.";   // 새로

    // 05장 ChatMemory 빈(최근 4개)과 따로 둔다. 상담은 대화가 길다
    private final ChatMemory memory = MessageWindowChatMemory.builder()
            .chatMemoryRepository(new InMemoryChatMemoryRepository())
            .maxMessages(20)
            .build();

    /**
     * answer      : 고객에게 보여 줄 답. 검사에 떨어지면 모델의 답 대신 HANDOFF
     * modelAnswer : 모델이 쓴 답 그대로 (비교용)
     * policies    : 이번 질문에서 searchPolicy 가 보여 준 조항
     */
    public record Reply(String answer, String modelAnswer, boolean verified, String problem,
                        Set<String> policies, Set<String> refundRequests) {
    }

    private final OrderClient orders;
    private final PolicyStore policy;
    private final ApprovalQueue approvals;

    public SupportAgent(OrderClient orders, PolicyStore policy, ApprovalQueue approvals) {
        this.orders = orders;
        this.policy = policy;
        this.approvals = approvals;
    }

    public Reply chat(ChatClient client, String customerId, String sessionId, String rawQuestion) {
        String question = PiiMasker.mask(rawQuestion);    // 바뀜: String → Reply
        String conversationId = customerId + ":" + sessionId;       // 고객이 다르면 대화도 다르다
        SupportTools tools = new SupportTools(customerId, orders, policy, approvals, conversationId);

        String modelAnswer;
        try {
            modelAnswer = text(client.prompt()
                    .system(SYSTEM)
                    .user(question)
                    .tools(tools)
                    .advisors(MessageChatMemoryAdvisor.builder(memory).build(), new LoopLogAdvisor(limits()))
                    .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId))
                    .call()
                    .chatResponse());
        } catch (RuntimeException e) {
            log.warn("[support] 모델 호출 실패: {}", e.getMessage());
            modelAnswer = null;
        }

        String problem = ReplyCheck.problem(modelAnswer, tools);         // 새로: 검사
        if (problem != null) {
            log.warn("[support] 검사 실패 → 상담원 연결: {} / 모델 답: {}", problem, modelAnswer);
        }

        String answer = problem == null ? modelAnswer : HANDOFF;
        return new Reply(answer, modelAnswer, problem == null, problem,
                tools.seenPolicies(), tools.openedRequests());
    }

    public List<Message> history(String customerId, String sessionId) {
        return memory.get(customerId + ":" + sessionId);
    }

    public void clear(String customerId, String sessionId) {
        memory.clear(customerId + ":" + sessionId);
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
                .maxCallsPerTool("requestRefund", 2)
                .onLimitExceeded(ToolCallLimitBehavior.RETURN_ERROR_RESPONSE)
                .build();
    }
}
