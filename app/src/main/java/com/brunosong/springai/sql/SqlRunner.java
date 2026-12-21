package com.brunosong.springai.sql;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.ResultSetMetaData;
import java.util.ArrayList;
import java.util.List;

/** 검사 → 읽기 전용 계정으로 실행 → 줄 수 자르기 */
@Component
public class SqlRunner {

    public static final int MAX_ROWS = 50;

    private final SqlGuard guard;
    private final JdbcTemplate jdbc;

    public SqlRunner(SqlGuard guard, @Qualifier("readerJdbc") JdbcTemplate jdbc) {
        this.guard = guard;
        this.jdbc = jdbc;
    }

    public QueryResult run(String sql) {
        String checked = guard.check(sql);
        return jdbc.query(checked, rs -> {
            ResultSetMetaData md = rs.getMetaData();
            List<String> columns = new ArrayList<>();
            for (int i = 1; i <= md.getColumnCount(); i++) columns.add(md.getColumnLabel(i).toLowerCase());

            List<List<Object>> rows = new ArrayList<>();
            boolean truncated = false;
            while (rs.next()) {
                if (rows.size() == MAX_ROWS) { truncated = true; break; }
                List<Object> row = new ArrayList<>();
                for (int i = 1; i <= md.getColumnCount(); i++) row.add(plain(rs.getObject(i)));
                rows.add(row);
            }
            return new QueryResult(checked, columns, rows, truncated);
        });
    }

    /** java.sql.Date 를 그대로 두면 JSON 에서 UTC 시각("2026-07-02T15:00:00Z")으로 바뀐다. 날짜로 바꿔 둔다 */
    private static Object plain(Object v) {
        if (v instanceof java.sql.Date d) return d.toLocalDate();
        if (v instanceof java.sql.Timestamp t) return t.toLocalDateTime();
        return v;
    }
}
