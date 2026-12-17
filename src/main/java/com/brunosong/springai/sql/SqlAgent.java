package com.brunosong.springai.sql;

import com.brunosong.springai.agent.LoopLogAdvisor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.model.tool.ToolCallLimitBehavior;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.stereotype.Component;

/** 질문 → (표 보기 → 쿼리 → 고치기) 루프 → 답 */
@Slf4j
@Component
public class SqlAgent {

    private static final String SYSTEM = """
            너는 쇼핑몰 DB 에 SQL 로 답하는 분석가다. DB 는 H2 다.
            - 먼저 listTables 로 표를 보고, 쓸 표는 describeTable 로 열을 확인한다. 표·열 이름을 짐작하지 않는다.
            - runQuery 로 SELECT 를 실행해 결과를 확인한다. 오류가 나면 고쳐서 다시 실행한다.
            - 답은 runQuery 결과에 나온 값으로만 쓴다. 원래 알던 지식이나 짐작으로 숫자를 쓰지 않는다.
            - 숫자는 결과에 나온 그대로 쓴다 (단위를 바꾸거나 반올림하지 않는다).
            - answer 는 한국어 한두 문장, sql 은 답을 낸 마지막 쿼리를 그대로 적는다.
            - DB 로 답할 수 없는 질문이면 answer 에 그렇게 쓰고 sql 은 빈 문자열로 둔다.
            """;

    private final SchemaReader schema;
    private final SqlRunner runner;

    public SqlAgent(SchemaReader schema, SqlRunner runner) {
        this.schema = schema;
        this.runner = runner;
    }

    /** queries: runQuery 를 부른 횟수 (실패 포함) / succeeded: 성공한 쿼리 수 */
    public record Result(String question, String answer, String sql, int queries, int succeeded) {
    }

    public Result ask(ChatClient client, String question) {
        SqlTools tools = new SqlTools(schema, runner);   // 질문마다 새 도구 (기록이 섞이지 않게)

        ToolCallingManager manager = ToolCallingManager.builder()
                .maxCallsPerTool("runQuery", 5)
                .maxTotalToolCalls(10)
                .onLimitExceeded(ToolCallLimitBehavior.RETURN_ERROR_RESPONSE)
                .build();

        SqlAnswer a = client.prompt()
                .system(SYSTEM)
                .user(question)
                .tools(tools)
                .advisors(new LoopLogAdvisor(manager))
                .call()
                .entity(SqlAnswer.class);

        log.info("[sql] 끝: 쿼리 {}번 (성공 {})", tools.attempts(), tools.ranOk().size());
        return new Result(question,
                a == null ? null : a.answer(),
                a == null ? null : a.sql(),
                tools.attempts(), tools.ranOk().size());
    }

}
