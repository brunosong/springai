package com.brunosong.springai.research;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/research")
public class ResearchController {

    private final SearchClient search;
    private final PageReader reader;

    private final ChatClient gemini;
    private final ChatClient ollama;

    private final ResearchWorker worker;

    public ResearchController(SearchClient search, PageReader reader,
                              @Qualifier("geminiChatClient") ChatClient gemini,
                              @Qualifier("ollamaChatClient") ChatClient ollama,
                              ResearchWorker worker) {
        this.search = search;
        this.reader = reader;
        this.gemini = gemini;
        this.ollama = ollama;
        this.worker = worker;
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
}