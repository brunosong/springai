package com.brunosong.springai.research;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

@Component
public class TavilySearchClient implements SearchClient {

    private final RestClient rest;
    private final boolean hasKey;

    public TavilySearchClient(@Value("${research.tavily.api-key:}") String apiKey) {
        this.hasKey = !apiKey.isBlank();
        this.rest = RestClient.builder()
                .baseUrl("https://api.tavily.com")
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .build();
    }

    // 응답에서 쓰는 필드만 받는다. 나머지(score, favicon ...)는 무시된다.
    record TavilyResponse(List<Item> results) {}
    record Item(String title, String url, String content) {}

    @Override
    public List<SearchResult> search(String query, int maxResults) {
        if (!hasKey) {
            throw new IllegalStateException("research.tavily.api-key 가 없다 (application-local.yaml)");
        }

        TavilyResponse res = rest.post().uri("/search")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of(
                        "query", query,
                        "max_results", maxResults,
                        "search_depth", "basic"  // 1 크레딧
                ))
                .retrieve()
                .body(TavilyResponse.class);

        if (res == null || res.results() == null) return List.of();
        return res.results().stream()
                .map(i -> new SearchResult(i.title, i.url, i.content))
                .toList();
    }
}
