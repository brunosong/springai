package com.brunosong.springai.sql;


import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/sql")
public class SqlController {

    private final SchemaReader schema;
    private final SqlRunner runner;

    public SqlController(SchemaReader schema, SqlRunner runner) {
        this.schema = schema;
        this.runner = runner;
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
}
