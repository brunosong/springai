package com.brunosong.springai.support;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 고객지원 규정을 조항 하나씩 벡터 저장소에 넣고 찾는다 */
@Slf4j
@Component
public class PolicyStore {

    static final String DOC = "support-policy";
    private static final Pattern HEADING = Pattern.compile("(?m)^## \\[(R\\d+)] (.+)$");

    public record Section(String id, String title, String text) {
    }

    private final VectorStore store;

    @Value("classpath:support/policy.md")
    private Resource file;

    public PolicyStore(VectorStore store) {
        this.store = store;
    }

    @PostConstruct
    void load() throws IOException {
        List<Section> sections = parse(file.getContentAsString(StandardCharsets.UTF_8));
        List<Document> docs = sections.stream()
                .map(s -> new Document(s.title() + "\n" + s.text(),
                        Map.of("doc", DOC, "section", s.id(), "title", s.title())))
                .toList();
        store.add(docs);
        log.info("[policy] 규정 {}개 조항 적재: {}", docs.size(), sections.stream().map(Section::id).toList());
    }

    /** "## [R1] 제목" 줄로 나눈다. 조항 하나 = 청크 하나 */
    static List<Section> parse(String text) {
        List<Section> out = new ArrayList<>();
        Matcher m = HEADING.matcher(text);
        List<int[]> starts = new ArrayList<>();
        List<String[]> heads = new ArrayList<>();
        while (m.find()) {
            starts.add(new int[]{m.start(), m.end()});
            heads.add(new String[]{m.group(1), m.group(2).strip()});
        }
        for (int i = 0; i < starts.size(); i++) {
            int bodyStart = starts.get(i)[1];
            int bodyEnd = i + 1 < starts.size() ? starts.get(i + 1)[0] : text.length();
            out.add(new Section(heads.get(i)[0], heads.get(i)[1], text.substring(bodyStart, bodyEnd).strip()));
        }
        return out;
    }

    public List<Section> search(String query) {
        List<Document> found = store.similaritySearch(SearchRequest.builder()
                .query(query)
                .topK(3)
                .filterExpression("doc == '" + DOC + "'")   // 08장 사내 규정과 섞이지 않게
                .build());
        return found.stream()
                .map(d -> {
                    String body = d.getText();
                    String text = body.contains("\n") ? body.substring(body.indexOf('\n') + 1) : body;
                    return new Section((String) d.getMetadata().get("section"),
                            (String) d.getMetadata().get("title"), text);
                })
                .toList();
    }
}
