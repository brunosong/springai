package com.brunosong.springai.research;

import lombok.extern.slf4j.Slf4j;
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

    public ResearchController(SearchClient search, PageReader reader) {
        this.search = search;
        this.reader = reader;
    }

    // ---------- 실습 1: 검색 도구 ----------
    @GetMapping("/search")
    public List<SearchResult> search(@RequestParam String q) {
        return search.search(q, 5);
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
}