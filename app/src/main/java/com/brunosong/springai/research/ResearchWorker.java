package com.brunosong.springai.research;

import com.brunosong.springai.agent.LoopLogAdvisor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.model.tool.ToolCallLimitBehavior;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 소주제 하나를 조사하는 에이전트 (12장 오케스트레이터-워커의 "워커") */
@Slf4j
@Component
public class ResearchWorker {

    private static final String SYSTEM = """
            너는 웹 조사원이다. 주어진 소주제 하나만 조사한다.
            - webSearch 로 찾고, 쓸 만한 결과 2~3개를 readPage 로 읽는다.
            - readPage 로 읽은 페이지에 실제로 적힌 사실만 적는다. 원래 알던 지식은 쓰지 않는다.
            - 사실 하나마다 그 사실이 적힌 페이지의 URL 을 그대로 적는다.
            - 사실은 3~6개, 한 문장씩, 숫자·날짜·이름처럼 구체적인 것 위주로 한국어로 적는다.
            - 찾지 못했으면 findings 를 빈 목록으로 둔다. 지어내지 않는다.
            """;

    private final SearchClient search;
    private final PageReader reader;

    private static final int MIN_PAGES = 2;

    public ResearchWorker(SearchClient search, PageReader reader) {
        this.search = search;
        this.reader = reader;
    }

    /** kept: 읽은 페이지가 출처인 사실 / dropped: 출처가 읽은 페이지가 아닌 사실 */
    public record Result(String subtopic,
                         List<Notes.Finding> kept,
                         List<Notes.Finding> dropped,
                         Map<String, String> sources,
                         String error) {

        static Result failed(String subtopic, Throwable e) {
            return new Result(subtopic, List.of(), List.of(), Map.of(), e.getMessage());
        }
    }

    private static List<Notes.Finding> findingsOf(Notes notes) {
        return notes == null || notes.findings() == null ? List.of() : notes.findings();
    }

    public Result research(ChatClient client, String question, String subtopic) {
        log.info("[worker] 시작: {}", subtopic);
        ResearchTools tools = new ResearchTools(search, reader);   // 조사원마다 새 도구 (기록이 섞이지 않게)

        ToolCallingManager manager = ToolCallingManager.builder()
                .maxCallsPerTool("webSearch", 3)
                .maxCallsPerTool("readPage", 4)
                .maxTotalToolCalls(7)
                .onLimitExceeded(ToolCallLimitBehavior.RETURN_ERROR_RESPONSE)
                .build();

        Notes notes = client.prompt()
                .system(SYSTEM)
                .user("전체 질문: %s\n이번 소주제: %s".formatted(question, subtopic))
                .tools(tools)
                .advisors(new LoopLogAdvisor(manager))
                .call()
                .entity(Notes.class);

        // 다시 한번 검수
//        List<Notes.Finding> all = new ArrayList<>(findingsOf(notes));
//
//        // 덜 읽고 끝냈으면 한 번 더 시킨다. "끝낼지"는 모델이 정하지만, "다시 시킬지"는 코드가 정한다.
//        if (tools.readPages().size() < MIN_PAGES && !tools.unreadUrls().isEmpty()) {
//            log.info("[worker] 읽은 페이지 {}개뿐 → 한 번 더: {}", tools.readPages().size(), subtopic);
//            Notes more = client.prompt()
//                    .system(SYSTEM)
//                    .user("""
//                            전체 질문: %s
//                            이번 소주제: %s
//                            이미 읽은 페이지: %s
//                            이미 적은 사실: %s
//                            아직 안 읽은 검색 결과: %s
//
//                            안 읽은 검색 결과 중 소주제와 관련 있는 것을 1~2개 readPage 로 더 읽고,
//                            새로 알게 된 사실만 findings 에 적어라. 이미 적은 사실은 다시 적지 않는다.
//                            """.formatted(question, subtopic, tools.readPages().keySet(),
//                            all.stream().map(Notes.Finding::claim).toList(), tools.unreadUrls()))
//                    .tools(tools)                          // 같은 도구 객체 → 읽은 기록이 이어진다
//                    .advisors(new LoopLogAdvisor(manager))
//                    .call()
//                    .entity(Notes.class);
//            all.addAll(findingsOf(more));
//        }

        // 출처 검사: notes.findings() 대신 all 로
        Map<String, String> read = tools.readPages();
        List<Notes.Finding> kept = new ArrayList<>();
        List<Notes.Finding> dropped = new ArrayList<>();
        for (Notes.Finding f : notes.findings()) {
            if (read.containsKey(ResearchTools.normalize(f.url()))) kept.add(f);
            else dropped.add(f);
        }

        log.info("[worker] 끝: {} (남김 {}, 버림 {}, 읽은 페이지 {})", subtopic, kept.size(), dropped.size(), read.size());
        return new Result(subtopic, kept, dropped, read, null);
    }
}
