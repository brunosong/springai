package com.brunosong.springai.research;

import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.evaluation.FactCheckingEvaluator;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.document.Document;
import org.springframework.ai.evaluation.EvaluationRequest;
import org.springframework.ai.evaluation.EvaluationResponse;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Slf4j
@RestController
@RequestMapping("/research")
public class ResearchController {

    private final SearchClient search;
    private final PageReader reader;

    private final ChatClient gemini;
    private final ChatClient ollama;

    private final ResearchWorker worker;
    private final ReportWriter writer;

    private final FactCheckingEvaluator factChecking;

    public ResearchController(SearchClient search, PageReader reader,
                              @Qualifier("geminiChatClient") ChatClient gemini,
                              @Qualifier("ollamaChatClient") ChatClient ollama,
                              ResearchWorker worker,
                              ReportWriter writer,
                              GoogleGenAiChatModel geminiModel) {
        this.search = search;
        this.reader = reader;
        this.gemini = gemini;
        this.ollama = ollama;
        this.worker = worker;
        this.writer = writer;

        // 16장과 같은 채점관: 시스템 메시지 없이, temperature 0
        ChatClient.Builder judge = ChatClient.builder(geminiModel)
                .defaultOptions(ChatOptions.builder().temperature(0.0));

        this.factChecking = FactCheckingEvaluator.builder(judge).build();
    }

    // ---------- 실습 1: 검색 도구 ----------
    @GetMapping("/search")
    public List<SearchResult> search(@RequestParam String q) {
        return search.search(q, ResearchTools.MAX_RESULTS);
    }

    // ---------- 실습 2: 페이지 읽기 ----------
    @GetMapping("/read")
    public Map<String, Object> read(@RequestParam String url) {
        try {
            PageReader.Page page = reader.read(url);
            String text = page.text();
            return Map.of("url", page.url(), "title", page.title(), "length", text.length(),
                    "preview", text.substring(0, Math.min(500, text.length())));
        } catch (Exception e) {
            return Map.of("url", url, "error", String.valueOf(e.getMessage()));
        }
    }

    // ---------- 실습 3: 소주제 나누기 ----------
    @GetMapping("/plan")
    public ResearchPlan plan(@RequestParam String q,
                             @RequestParam(defaultValue = "ollama") String model) {
        return makePlan(pick(model), q);
    }

    // ---------- 실습 4: 조사원 한 명 ----------
    @GetMapping("/worker")
    public ResearchWorker.Result worker(@RequestParam String q,
                                        @RequestParam String subtopic,
                                        @RequestParam(defaultValue = "ollama") String model) {
        return worker.research(pick(model), q, subtopic);
    }

    // ---------- 실습 5, 6: 전체 ----------
    @GetMapping("/run")
    public Map<String, Object> run(@RequestParam String q,
                                   @RequestParam(defaultValue = "ollama") String model,
                                   @RequestParam(defaultValue = "2") int parallel) {
        long start = System.currentTimeMillis();
        ChatClient client = pick(model);

        // ① 계획
        ResearchPlan plan = makePlan(client, q);
        log.info("[research] 소주제 {}", plan.subtopics());

        // ② 조사원들을 병렬로. 한 명이 실패해도 나머지는 살린다
        List<ResearchWorker.Result> results = getResults(q, parallel, plan, client);

        // ③ 보고서
        ReportWriter.Report report = writer.write(client, q, results);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("plan", plan.subtopics());
        out.put("workers", results.stream().map(r -> Map.of(
                "subtopic", r.subtopic(),
                "kept", r.kept().size(),
                "dropped", r.dropped(),
                "pages", r.sources().size(),
                "error", String.valueOf(r.error()))).toList());
        out.put("citations", report.citations());
        out.put("millis", System.currentTimeMillis() - start);
        out.put("report", report.markdown());
        return out;
    }

    // ---------- 실습 6: 문장 하나 ↔ 노트 하나 ----------
    @GetMapping("/factcheck")
    public Map<String, Object> factcheck(@RequestParam String sentence, @RequestParam String note) {

        List<Document> documents = List.of(new Document(note));
        EvaluationRequest evaluationRequest = new EvaluationRequest(documents, note);

        EvaluationResponse r = factChecking.evaluate(evaluationRequest);

        return Map.of("sentence", sentence, "note", note, "pass", r.isPass());
    }

    private List<ResearchWorker.Result> getResults(String q, int parallel, ResearchPlan plan, ChatClient client) {
        List<ResearchWorker.Result> results;
        try (ExecutorService pool = Executors.newFixedThreadPool(Math.clamp(parallel, 1, 4))) {
            List<CompletableFuture<ResearchWorker.Result>> futures = plan.subtopics().stream()
                    .map(s -> CompletableFuture
                            .supplyAsync(() -> worker.research(client, q, s), pool)
                            .exceptionally(e -> {
                                log.warn("[research] 조사 실패: {} {}", s, e.getMessage());
                                return ResearchWorker.Result.failed(s, e);
                            }))
                    .toList();
            results = futures.stream().map(CompletableFuture::join).toList();
        }
        return results;
    }

    private ChatClient pick(String model) {
        return "gemini".equals(model) ? gemini : ollama;
    }

    private ResearchPlan makePlan(ChatClient client, String q) {
        ResearchPlan plan = client.prompt()
                .system("""
                        너는 리서치 계획을 세운다. 질문에 답하려면 무엇을 따로 조사해야 하는지 소주제로 나눈다.
                        - 소주제는 2~4개, 서로 겹치지 않게
                        - 소주제 하나는 검색 몇 번으로 답을 찾을 수 있을 만큼 좁게
                        - 소주제는 한국어 한 문장
                        """)
                .user(q)
                .call()
                .entity(ResearchPlan.class);
        if (plan == null || plan.subtopics() == null || plan.subtopics().isEmpty()) {
            return new ResearchPlan(List.of(q));          // 나누기에 실패하면 질문 하나로 조사
        }
        return new ResearchPlan(plan.subtopics().stream().limit(4).toList());   // 모델이 많이 줘도 4개까지
    }

    // ---------- 실습 6: 문장마다 "인용한 노트에 정말 그렇게 적혀 있나" ----------
    private static final int MAX_CHECKS = 8;   // 무료 키 429 를 피하려고 문장 수를 제한

    private Map<String, Object> factCheck(ReportWriter.Report report) {
        List<Map<String, Object>> rows = new ArrayList<>();
        int pass = 0;
        for (String sentence : citedSentences(report.markdown())) {
            if (rows.size() >= MAX_CHECKS) break;

            List<Document> docs = CitationChecker.numbersIn(sentence).stream()
                    .flatMap(n -> report.claimsBySource().getOrDefault(n, List.of()).stream())
                    .map(Document::new)
                    .toList();
            if (docs.isEmpty()) continue;    // 없는 번호만 인용한 문장은 인용 검사에서 이미 걸렸다

            EvaluationResponse r = factChecking.evaluate(new EvaluationRequest(docs, sentence));
            if (r.isPass()) pass++;
            rows.add(Map.of("sentence", sentence, "pass", r.isPass()));
        }
        return Map.of("pass", pass, "total", rows.size(), "rows", rows);
    }

    /** 보고서 본문(참고 자료 앞)에서 인용이 달린 문장만 */
    static List<String> citedSentences(String markdown) {
        String body = markdown.split("\\n## 참고 자료")[0];
        List<String> result = new ArrayList<>();
        for (String line : body.split("\\n")) {
            if (line.strip().startsWith("#")) continue;
            for (String s : line.split("(?<=[.!?])\\s+")) {
                // "[1]." 처럼 번호만 떨어져 나온 조각은 문장이 아니다
                String text = s.replaceAll(CitationChecker.CITE.pattern(), "").replaceAll("[\\s.!?]", "");
                if (CitationChecker.CITE.matcher(s).find() && text.length() >= 2) {
                    result.add(s.strip());
                }
            }
        }
        return result;
    }
}