package com.brunosong.springai.sql;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/sql")
public class SqlController {

    private final SchemaReader schema;
    private final SqlRunner runner;
    private final ChatClient gemini;
    private final ChatClient ollama;
    private final SqlAgent agent;

    public SqlController(SchemaReader schema, SqlRunner runner,
                         @Qualifier("geminiChatClient") ChatClient gemini,
                         @Qualifier("ollamaChatClient") ChatClient ollama,
                         SqlAgent agent) {
        this.schema = schema;
        this.runner = runner;
        this.gemini = gemini;
        this.ollama = ollama;
        this.agent = agent;
    }

    // ---------- 실습 1: 스키마 보기 ----------
    @GetMapping("/schema")
    public String schema() {
        return schema.listTables() + "\n" + schema.describeAll();
    }

    // ---------- 실습 2: 검사하고 실행하기 (모델 없음) ----------
    @GetMapping("/run")
    public Map<String, Object> run(@RequestParam String sql) {
        Map<String, Object> out = new LinkedHashMap<>();
        try {
            QueryResult r = runner.run(sql);
            out.put("ok", true);
            out.put("columns", r.columns());
            out.put("rows", r.rows());
            out.put("truncated", r.truncated());
        } catch (SqlGuard.Rejected e) {
            out.put("ok", false);
            out.put("rejectedBy", "SqlGuard");
            out.put("message", e.getMessage());
        } catch (DataAccessException e) {
            out.put("ok", false);
            out.put("rejectedBy", "DB");
            out.put("message", e.getMostSpecificCause().getMessage());
        }
        return out;
    }

    private ChatClient pick(String model) {
        return "gemini".equals(model) ? gemini : ollama;
    }

    // ---------- 실습 3: 한 번에 SQL 만들기 ----------
    public record SqlDraft(String sql) {}

    @GetMapping("/once")
    public Map<String, Object> once(@RequestParam String q,
                                    @RequestParam(defaultValue = "ollama") String model) {
        SqlDraft draft = pick(model).prompt()
                .system("""
                        너는 H2 DB 의 SELECT 문을 만든다. 아래 표만 쓴다.
                        %s
                        질문에 답하는 SELECT 문 하나를 sql 에 넣는다. 끝에 ; 를 붙이지 않는다.
                        """.formatted(schema.describeAll()))
                .user(q)
                .call()
                .entity(SqlDraft.class);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sql", draft == null ? null : draft.sql());
        out.putAll(run(draft == null ? "" : draft.sql()));
        return out;
    }

    // ---------- 실습 4: SQL 에이전트 ----------
    @GetMapping("/ask")
    public SqlAgent.Result ask(@RequestParam String q,
                               @RequestParam(defaultValue = "ollama") String model) {
        return agent.ask(pick(model), q);
    }

    // ---------- 실습 6: 평가 세트 ----------
    @GetMapping("/eval")
    public Map<String, Object> eval(@RequestParam(defaultValue = "ollama") String model) {
        List<Map<String, Object>> rows = new ArrayList<>();
        int pass = 0;
        for (SqlEval.Case c : SqlEval.CASES) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("question", c.question());
            try {
                SqlAgent.Result r = agent.ask(pick(model), c.question());
                QueryResult gold = runner.run(c.goldSql());
                boolean ok = r.result() != null && SqlEval.sameResult(gold, r.result());
                if (ok) pass++;
                row.put("pass", ok);
                row.put("answer", r.answer());
                row.put("sql", r.sql());
                row.put("expected", gold.rows());
                row.put("got", r.result() == null ? null : r.result().rows());
                row.put("verified", r.verified());
                row.put("retried", r.retried());
                row.put("queries", r.queries());
            } catch (Exception e) {
                row.put("pass", false);
                row.put("error", e.getMessage());
            }
            rows.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("model", model);
        out.put("pass", pass);
        out.put("total", SqlEval.CASES.size());
        out.put("cases", rows);
        return out;
    }

}
