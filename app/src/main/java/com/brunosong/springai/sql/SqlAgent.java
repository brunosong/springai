package com.brunosong.springai.sql;

import com.brunosong.springai.agent.LoopLogAdvisor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.model.tool.ToolCallLimitBehavior;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 질문 → (표 보기 → 쿼리 → 고치기) 루프 → 답
 */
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

    private static final String ANSWER_ONLY = """
            질문과, 그 질문에 답하려고 실행한 SQL 의 결과가 주어진다.
            결과에 있는 값만 써서 한국어 한두 문장으로 답한다. 숫자는 결과에 나온 그대로 쓴다.
            결과가 질문에 답하지 못하면 그렇게 말한다.
            """;

    static final String NOT_VERIFIED = "확인된 답을 만들지 못했다. 질문을 바꿔서 다시 물어봐 달라.";

    private final SchemaReader schema;
    private final SqlRunner runner;

    public SqlAgent(SchemaReader schema, SqlRunner runner) {
        this.schema = schema;
        this.runner = runner;
    }

    /**
     * answer      : 사용자에게 보여 줄 답. 검사에 떨어지면 모델의 답 대신 NOT_VERIFIED
     * modelAnswer : 모델이 쓴 답 그대로 (비교용)
     * verified    : 검사 세 가지를 모두 통과했나
     * problem     : 떨어졌다면 왜
     * result      : 코드가 sql 을 다시 돌린 결과 (화면에 보여 줄 진짜 값)
     * queries     : runQuery 를 부른 횟수 (실패 포함)
     */
    public record Result(String question, String answer, String modelAnswer, String sql, boolean verified,
                         String problem, boolean retried, QueryResult result, int queries) {
    }

    /**
     * 검사 결과. notRun: SQL 은 썼는데 돌려 보지 않았다
     */
    private record Check(QueryResult result, String problem, boolean notRun) {
        Check(QueryResult result, String problem) {
            this(result, problem, false);
        }

        boolean ok() {
            return problem == null;
        }
    }

    public Result ask(ChatClient client, String question) {
        SqlTools tools = new SqlTools(schema, runner);   // 질문마다 새 도구 (기록이 섞이지 않게)

        SqlAnswer sqlAnswer = loop(client, tools, question);
        Check check = check(sqlAnswer, tools, question);
        boolean retried = false;

        // 검사에 떨어지면 한 번만 더 (12장 평가-개선). 떨어진 이유에 따라 고치는 길이 다르다
        if (!check.ok()) {
            log.info("[sql] 검사 실패 → 한 번 더: {}", check.problem());
            retried = true;
            String reason = check.problem();
            boolean fixed = false;

            if (check.notRun()) {
                // 길 ①: SQL 은 썼는데 안 돌렸다 → 코드가 대신 runQuery 를 부른다
                String table = tools.runQuery(sqlAnswer.sql());
                if (tools.ranOk().containsKey(SqlTools.normalize(sqlAnswer.sql()))) {
                    // 돌아갔다 → 결과를 주고 답 문장만 다시 쓰게 한다 (도구 없이 모델 1번)
                    String answer = client.prompt()
                            .system(ANSWER_ONLY)
                            .user("질문: %s\nSQL: %s\n결과:\n%s".formatted(question, sqlAnswer.sql(), table))
                            .call()
                            .content();
                    sqlAnswer = new SqlAnswer(answer, sqlAnswer.sql());
                    fixed = true;
                } else {
                    reason = "답에 적은 SQL 을 실행해 보니 — " + table;
                }
            }
            if (!fixed) {
                // 길 ②: 이유를 붙여 루프를 한 번 더 돌린다
                sqlAnswer = loop(client, tools, """
                        %s
                        
                        (앞선 답이 검사에서 떨어졌다: %s
                         표와 열을 describeTable 로 확인하고, runQuery 로 실행해 본 결과로만 다시 답하라.)
                        """.formatted(question, reason));
            }
            check = check(sqlAnswer, tools, question);
        }

        String modelAnswer = sqlAnswer == null ? null : sqlAnswer.answer();
        String sql = sqlAnswer == null ? null : sqlAnswer.sql();
        log.info("[sql] 끝: verified={}, problem={}, 쿼리 {}번", check.ok(), check.problem(), tools.attempts());
        return new Result(question, check.ok() ? modelAnswer : NOT_VERIFIED, modelAnswer, sql, check.ok(), check.problem(), retried, check.result(), tools.attempts());
    }

    private SqlAnswer loop(ChatClient client, SqlTools tools, String userText) {

        ToolCallingManager manager = ToolCallingManager.builder()
                .maxCallsPerTool("runQuery", 5)
                .maxTotalToolCalls(10)
                .onLimitExceeded(ToolCallLimitBehavior.RETURN_ERROR_RESPONSE)
                .build();

        try {

            return client.prompt().system(SYSTEM)
                    .user(userText)
                    .tools(tools)
                    .advisors(new LoopLogAdvisor(manager))
                    .call()
                    .entity(SqlAnswer.class);

        } catch (RuntimeException e) {
            // 작은 모델은 JSON 뒤에 찌꺼기(<tool_call|> 같은 것)를 붙이기도 한다. 변환 실패 = 검사 실패로 본다
            log.warn("[sql] 답을 읽지 못함: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 검사 세 가지: ① 돌려 본 SQL 인가 ② 지금 다시 돌려도 되나 ③ 답의 숫자가 결과에 있나
     */
    private Check check(SqlAnswer a, SqlTools tools, String question) {
        if (a == null) {
            return new Check(null, "답을 JSON 으로 읽지 못했다");
        }

        if (a.sql() == null || a.sql().isBlank()) {
            return new Check(null, "SQL 없이 답했다");
        }

        // ① 답에 적은 SQL 을 루프 안에서 정말 성공적으로 돌려 봤나 (17장 출처 검사와 같은 생각)
        if (!tools.ranOk().containsKey(SqlTools.normalize(a.sql()))) {
            return new Check(null, "답에 적은 SQL 을 runQuery 로 실행한 적이 없다", true);
        }

        // ② 코드가 그 SQL 을 다시 돌린다. 사용자에게는 모델의 말이 아니라 이 결과를 보여 준다
        QueryResult result;
        try {
            result = runner.run(a.sql());
        } catch (Exception e) {
            return new Check(null, "SQL 을 다시 실행하지 못했다: " + e.getMessage());
        }

        // ③ 답에 나온 숫자가 결과(또는 질문)에 있나
        List<String> unsupported = NumberCheck.unsupported(a.answer(), question, result);
        if (!unsupported.isEmpty()) {
            return new Check(result, "답의 숫자 " + unsupported + " 가 쿼리 결과에 없다");
        }
        return new Check(result, null);
    }

}
