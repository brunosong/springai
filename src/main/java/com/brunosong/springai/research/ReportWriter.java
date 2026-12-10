package com.brunosong.springai.research;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 조사원들의 노트를 모아 출처 번호를 붙이고, 보고서를 쓰게 한다 */
@Component
public class ReportWriter {

    private static final String SYSTEM = """
            너는 리서치 보고서 작성자다. 아래 "조사 노트"만 가지고 질문에 답하는 보고서를 쓴다.
            - 노트에 없는 내용은 쓰지 않는다. 원래 알던 지식도 쓰지 않는다.
            - 문장마다 근거가 된 노트의 번호를 마침표 앞에 붙인다. 예: 환불은 7일 안에 된다[2].
            - 번호는 노트에 있는 번호만 쓴다. 새 번호를 만들지 않는다.
            - URL 과 참고 자료 목록은 쓰지 않는다. (프로그램이 붙인다)
            - 노트끼리 내용이 다르면 둘 다 적고 다르다고 밝힌다.
            - 마크다운으로: 제목 한 줄, 한 줄 요약, 소제목별 문단, 마지막에 "## 한계" (노트로 답하지 못한 부분)
            """;

    public record Source(int no, String url, String title) {}

    public record Report(String markdown,
                         List<Source> sources,
                         Map<Integer, List<String>> claimsBySource,
                         CitationChecker.Result citations) {}

    public Report write(ChatClient client, String question, List<ResearchWorker.Result> results) {
        // ① 출처에 번호 붙이기: 같은 URL 은 같은 번호 (조사원이 달라도)
        Map<String, Source> sources = new LinkedHashMap<>();
        Map<Integer, List<String>> claimsBySource = new LinkedHashMap<>();
        StringBuilder notes = new StringBuilder();

        for (ResearchWorker.Result r : results) {
            if (r.kept().isEmpty()) continue;
            notes.append("### ").append(r.subtopic()).append('\n');
            for (Notes.Finding f : r.kept()) {
                String key = ResearchTools.normalize(f.url());
                Source s = sources.computeIfAbsent(key,
                        k -> new Source(sources.size() + 1, k, r.sources().getOrDefault(k, k)));
                claimsBySource.computeIfAbsent(s.no(), n -> new ArrayList<>()).add(f.claim());
                notes.append("- ").append(f.claim()).append(" [").append(s.no()).append("]\n");
            }
        }
        if (sources.isEmpty()) {
            return new Report("조사 노트가 비어서 보고서를 쓸 수 없다.", List.of(), Map.of(),
                    CitationChecker.check("", 0));
        }

        // ② 보고서 쓰기: 모델은 [번호] 만 쓴다
        String body = client.prompt()
                .system(SYSTEM)
                .user("질문: " + question + "\n\n조사 노트:\n" + notes)
                .call()
                .content();
        if (body == null) body = "";

        // ③ 인용 검사 + 참고 자료는 코드가 붙인다 (모델이 URL 을 옮겨 적다 틀리는 일이 없다)
        List<Source> list = List.copyOf(sources.values());
        CitationChecker.Result check = CitationChecker.check(body, list.size());

        StringBuilder md = new StringBuilder(body.strip()).append("\n\n## 참고 자료\n");
        for (Source s : list) {
            md.append(s.no()).append(". [").append(s.title()).append("](").append(s.url()).append(")\n");
        }
        return new Report(md.toString(), list, claimsBySource, check);
    }


}
