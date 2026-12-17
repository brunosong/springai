package com.brunosong.springai.sql;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.dao.DataAccessException;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * SQL 에이전트가 쓰는 도구. 질문마다 새로 만든다.
 * 성공한 쿼리를 기록해 두었다가, 모델이 최종 답에 적은 SQL 이 정말 돌려 본 것인지 검사한다.
 */
@Slf4j
public class SqlTools {

    private final SchemaReader schema;
    private final SqlRunner runner;
    private final Map<String, QueryResult> ranOk = new ConcurrentHashMap<>();   // 다듬은 SQL → 결과
    private final AtomicInteger attempts = new AtomicInteger();                 // runQuery 를 부른 횟수 (실패 포함)

    public SqlTools(SchemaReader schema, SqlRunner runner) {
        this.schema = schema;
        this.runner = runner;
    }

    public Map<String, QueryResult> ranOk() {
        return Map.copyOf(ranOk);
    }

    public int attempts() {
        return attempts.get();
    }

    @Tool(description = "쓸 수 있는 표 이름과 설명을 본다. 가장 먼저 부른다")
    public String listTables() {
        log.info("[tool] listTables()");
        return schema.listTables();
    }

    @Tool(description = "표 하나의 열 이름, 타입, 설명을 본다. 쿼리에 쓰기 전에 그 표를 꼭 본다. 설명에 코드값(예: 상태 코드)이 적혀 있으면 그 값을 그대로 쓴다.")
    public String describeTable(@ToolParam(description = "표 이름 (listTables 결과 그대로)") String table) {
        log.info("[tool] describeTable({})", table);
        return schema.describe(table);
    }

    @Tool(description = "SELECT 문 하나를 실행하고 결과 표를 본다. 결과는 최대 " + SqlRunner.MAX_ROWS +
            "줄. 오류가 나면 오류를 보고 고쳐서 다시 부른다.")
    public String runQuery(@ToolParam(description = "실행할 SELECT 문 하나 (H2 문법 끝에 ; 없이") String sql) {
        log.info("[tool] runQuery({})", sql);
        attempts.incrementAndGet();

        try {
            QueryResult result = runner.run(sql);
            ranOk.put(normalize(sql), result);
            return result.toText();
        } catch (SqlGuard.Rejected e) {
            log.warn("[tool] 거절: {}", e.getMessage());
            return "실행하지 않았다: " + e.getMessage();
        } catch (DataAccessException e) {
            String msg = e.getMostSpecificCause().getMessage();
            log.warn("[tool] 실패: {}", msg);
            return "실행 오류: " + cut(msg, 300) + " — describeTable 로 열 이름을 확인하고 고쳐서 다시 실행하라.";
        }
    }

    /** 공백·끝의 ; 차이를 없앤다 */
    static String normalize(String sql) {
        if (sql == null) return "";
        String s = sql.strip().replaceAll("\\s+", " ");
        while (s.endsWith(";")) s = s.substring(0, s.length() - 1).strip();
        return s;
    }

    private static String cut(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

}
