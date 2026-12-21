package com.brunosong.springai.sql;

/** 에이전트의 최종 답: 한국어 답 + 그 답을 낸 SQL */
public record SqlAnswer(String answer, String sql) {
}
