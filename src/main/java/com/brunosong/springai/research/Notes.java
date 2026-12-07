package com.brunosong.springai.research;

import java.util.List;

/** 조사원 한 명의 결과: 사실 한 줄 + 그 사실을 읽은 URL */
public record Notes(String subtopic, List<Finding> findings) {

    public record Finding(String claim, String url) {}
}
