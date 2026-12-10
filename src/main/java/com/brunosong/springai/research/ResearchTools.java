package com.brunosong.springai.research;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 조사원 한 명이 쓰는 도구. 조사원(소주제)마다 새로 만든다.
 * 검색한 URL, 실제로 읽은 URL 을 기록해 두었다가 출처 검사에 쓴다.
 */
@Slf4j
public class ResearchTools {

    static final int MAX_CHARS = 4000;    // 페이지 하나에서 모델에 넘기는 최대 글자 수 (문맥 예산)
    static final int MAX_RESULTS = 5;

    private final SearchClient search;
    private final PageReader reader;
    private final Set<String> searchedUrls = ConcurrentHashMap.newKeySet();
    private final Map<String, String> readPages = new ConcurrentHashMap<>();   // URL → 제목

    public ResearchTools(SearchClient search, PageReader reader) {
        this.search = search;
        this.reader = reader;
    }

    /** 이번 조사에서 실제로 읽은 페이지 (URL → 제목) */
    public Map<String, String> readPages() {
        return Map.copyOf(readPages);
    }

    @Tool(description = "웹을 검색한다. 결과는 제목, URL, 짧은 요약이다. 요약만 보고 결론 내지 말고, " +
            "쓸 만한 결과는 readPage 로 본문을 읽는다.")
    public String webSearch(@ToolParam(description = "검색어. 문장이 아니라 핵심 단어 2~6개") String query) {

        log.info("[tool] webSearch({})", query);

        try {
            List<SearchResult> results = search.search(query, MAX_RESULTS);
            if (results.isEmpty()) {
                return "검색 결과가 없다. 다른 검색어(영어, 더 짧게)로 다시 찾아라.";
            }
            StringBuilder sb = new StringBuilder("검색 결과 " + results.size() + "개\n");
            for (SearchResult r : results) {
                searchedUrls.add(normalize(r.url()));
                sb.append("- ").append(r.title()).append('\n')
                        .append("  URL: ").append(r.url()).append('\n')
                        .append("  요약: ").append(cut(r.snippet(), 200)).append('\n');
            }
            return sb.toString();
        } catch (Exception e) {
            log.warn("[tool] webSearch 실패: {}", e.getMessage());
            return "검색 실패: " + e.getMessage();
        }
    }

    @Tool(description = "웹 페이지 본문을 읽는다. webSearch 결과에 나온 URL 만 넣는다. 조사 노트의 사실은 반드시 이 도구로 읽은 페이지에서만 가져온다.")
    public String readPage(@ToolParam(description = "읽을 페이지 URL (webSearch 결과의 URL 그대로)") String url) {

        log.info("[tool] readPage({})", url);
        String key = normalize(url);

        // 검색 결과에 없던 URL 은 읽지 않는다. 모델이 지어낸 URL, 페이지 글에 숨은 지시가 시킨 URL 을 막는다.
        if (!searchedUrls.contains(key)) {
            return "검색 결과에 없던 URL 이라 읽지 않는다. webSearch 결과의 URL 을 그대로 넣어라.";
        }
        try {
            PageReader.Page page = reader.read(url.strip());

            String text = page.text();
            if (text.isBlank()) {
                return "본문이 비어 있다. 다른 결과를 읽어라.";
            }

            readPages.put(key, page.title());
            if (text.length() > MAX_CHARS) {
                text = text.substring(0, MAX_CHARS)
                        + "\n…(잘림: 전체 " + page.text().length() + "자 중 " + MAX_CHARS + "자)";
            }
            return "제목: " + page.title() + "\nURL: " + url.strip() + "\n\n" + text;
        } catch (Exception e) {
            log.warn("[tool] readPage 실패: {} {}", url, e.getMessage());
            return "읽기 실패: " + e.getMessage() + " — 다른 결과를 읽어라.";
        }
    }

    /** 같은 주소를 같게 보도록 다듬는다 (앞뒤 공백, 끝의 /, #조각) */
    static String normalize(String url) {
        if (url == null) return "";
        String u = url.strip();
        int hash = u.indexOf('#');
        if (hash >= 0) u = u.substring(0, hash);
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    private static String cut(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    /** 검색 결과에는 있었지만 아직 안 읽은 URL */
    public List<String> unreadUrls() {
        return searchedUrls.stream().filter(u -> !readPages.containsKey(u)).toList();
    }

}
