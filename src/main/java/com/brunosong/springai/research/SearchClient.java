package com.brunosong.springai.research;

import java.util.List;

/** 웹 검색 한 번. 구현을 바꿔 끼울 수 있게 인터페이스로 둔다 (Tavily, Wikipedia ...) */
public interface SearchClient {
    List<SearchResult> search(String query, int maxResults);
}