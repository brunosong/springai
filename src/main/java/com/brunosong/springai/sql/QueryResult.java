package com.brunosong.springai.sql;

import java.util.List;

/** 쿼리 결과: 열 이름, 줄들, 잘렸는지 */
public record QueryResult(String sql, List<String> columns, List<List<Object>> rows, boolean truncated) {

    /** 모델에게 보여 줄 표 모양 글 */
    public String toText() {
        StringBuilder sb = new StringBuilder();
        sb.append(String.join(" | ", columns)).append('\n');
        for (List<Object> row : rows) {
            sb.append(String.join(" | ", row.stream().map(String::valueOf).toList())).append('\n');
        }
        sb.append("(").append(rows.size()).append("줄");
        if (truncated) sb.append(", 더 있지만 ").append(SqlRunner.MAX_ROWS).append("줄에서 잘랐다");
        sb.append(")");
        if (rows.isEmpty()) {
            sb.append("\n0줄이다. WHERE 의 값이 DB 에 저장된 값과 다를 수 있다 (예: '취소' 와 'CANCELLED'). "
                    + "describeTable 설명이나 SELECT DISTINCT 로 실제 값을 확인하라.");
        }
        return sb.toString();
    }
}
