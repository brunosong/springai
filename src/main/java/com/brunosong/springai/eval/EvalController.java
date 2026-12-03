package com.brunosong.springai.eval;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.evaluation.FactCheckingEvaluator;
import org.springframework.ai.chat.evaluation.RelevancyEvaluator;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.document.Document;
import org.springframework.ai.evaluation.EvaluationRequest;
import org.springframework.ai.evaluation.EvaluationResponse;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/eval")
public class EvalController {

    private final VectorStore vectorStore;
    private final ChatClient gemini;
    private final ChatClient ollama;
    private final RelevancyEvaluator relevancy;
    private final FactCheckingEvaluator factChecking;
    private final ScoreEvaluator score;

    public EvalController(VectorStore vectorStore,
                          GoogleGenAiChatModel geminiModel,
                          @Qualifier("geminiChatClient") ChatClient gemini,
                          @Qualifier("ollamaChatClient") ChatClient ollama) {
        this.vectorStore = vectorStore;
        this.gemini = gemini;
        this.ollama = ollama;

        // 채점용 클라이언트는 새로 만든다 (이유는 3-3)
        ChatClient.Builder judge = ChatClient.builder(geminiModel)
                .defaultOptions(ChatOptions.builder().temperature(0.0));
        this.relevancy = RelevancyEvaluator.builder().chatClientBuilder(judge).build();

        this.factChecking = FactCheckingEvaluator.builder(judge).build();

        this.score = new ScoreEvaluator(judge);
    }

    @GetMapping("/relevancy")
    public Map<String, Object> relevancy(@RequestParam String q,
                                         @RequestParam(defaultValue = "ollama") String model) {

        Answer a = askWithRag(q, model);
        EvaluationResponse r =
                relevancy.evaluate(new EvaluationRequest(q, a.docs(), a.text()));

        return result(q,a,r);
    }

    @GetMapping("/fact")
    public Map<String, Object> fact(@RequestParam String q,
                                    @RequestParam(required = false) String answer,
                                    @RequestParam(defaultValue = "ollama") String model) {
        Answer a = askWithRag(q, model);
        if (answer != null) {
            a = new Answer(answer, a.docs());       // 문서는 그대로, 답만 바꿔치기
        }
        EvaluationResponse evaluate =
                factChecking.evaluate(new EvaluationRequest(a.docs(), a.text()));

        return result(q,a,evaluate);
    }

    @GetMapping("/suite")
    public Map<String, Object> suite(@RequestParam(defaultValue = "ollama") String model) {
        List<String> questions = List.of(
                "환불은 언제까지 신청할 수 있어?",
                "배송은 며칠 걸려?",
                "해외로도 보내 줘?",
                "주문 취소는 언제까지 돼?",
                "비밀번호를 잊어버렸어",
                "포인트는 얼마나 쌓여?",
                "고객센터는 몇 시에 열어?",
                "반품 택배비는 누가 내?"
        );

        List<Map<String, Object>> cases = new ArrayList<>();
        int relPass = 0, factPass = 0;

        for (String q : questions) {
            Answer a = askWithRag(q, model);
            boolean rel = relevancy.evaluate(new EvaluationRequest(q, a.docs(), a.text())).isPass();
            boolean fact = factChecking.evaluate(new EvaluationRequest(a.docs(), a.text())).isPass();

            if (rel) relPass++;
            if (fact) factPass++;
            log.info("[eval] {} | relevancy={} fact={}", q, rel, fact);

            Map<String, Object> c = new LinkedHashMap<>();
            c.put("question", q);
            c.put("answer", a.text());
            c.put("relevancy", rel);
            c.put("fact", fact);
            cases.add(c);

        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("model", model);
        out.put("relevancyPassRate", relPass + "/" + questions.size());
        out.put("factPassRate", factPass + "/" + questions.size());
        out.put("cases", cases);
        return out;
    }

    @GetMapping("/score")
    public Map<String, Object> score(@RequestParam String q,
                                     @RequestParam(required = false) String answer,
                                     @RequestParam(defaultValue = "ollama") String model) {
        Answer a = askWithRag(q, model);
        if (answer != null) a = new Answer(answer, a.docs());
        EvaluationResponse r = score.evaluate(new EvaluationRequest(q, a.docs(), a.text()));

        Map<String, Object> out = result(q, a, r);
        out.put("feedback", r.getFeedback());
        out.put("metadata", r.getMetadata());
        return out;
    }

    private record Answer(String text, List<Document> docs) {}

    @SuppressWarnings("unchecked")
    private Answer askWithRag(String q, String model) {
        ChatClient client = "gemini".equals(model) ? gemini : ollama;
        ChatClientResponse res = client.prompt()
                .user(q)
                .advisors(QuestionAnswerAdvisor.builder(vectorStore).searchRequest(SearchRequest.builder()
                                .topK(1)
                        .build()).build())
                .call()
                .chatClientResponse();

        List<Document> documents =
                (List<Document>) res.context().get(QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS);

        String text = res.chatResponse().getResult().getOutput().getText();
        return new Answer(text, documents == null ? List.of() : documents);
    }

    private Map<String, Object> result(String q, Answer a, EvaluationResponse r) {
        Map<String, Object> out = new LinkedHashMap<>();   // 순서 유지 (Map.of는 순서가 섞인다)
        out.put("question", q);
        out.put("answer", a.text());
        out.put("documents", a.docs().stream().map(Document::getText).toList());
        out.put("pass", r.isPass());
        out.put("score", r.getScore());
        return out;
    }
}