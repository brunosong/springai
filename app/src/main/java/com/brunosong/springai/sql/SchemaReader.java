package com.brunosong.springai.sql;


import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** DB 에서 표·열 설명을 읽어 모델이 읽기 좋은 글로 만든다 */
@Component
public class SchemaReader {

    private final JdbcTemplate jdbc;

    public SchemaReader(@Qualifier("readerJdbc") JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 허락한 표 이름과 설명 */
    public String listTables() {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT LOWER(TABLE_NAME) AS name, REMARKS AS remarks
                FROM INFORMATION_SCHEMA.TABLES
                WHERE TABLE_SCHEMA = 'PUBLIC' ORDER BY TABLE_NAME""");
        StringBuilder sb = new StringBuilder();
        for (Map<String, Object> r : rows) {
            String name = (String) r.get("name");
            if (!SqlGuard.ALLOWED_TABLES.contains(name)) continue;    // 권한과 별개로 한 번 더 거른다
            sb.append("- ").append(name);
            if (r.get("remarks") != null) sb.append(" : ").append(r.get("remarks"));
            sb.append('\n');
        }
        return sb.toString();
    }

    /** 표 하나의 열: 이름, 타입, 설명 */
    public String describe(String table) {
        String name = SqlGuard.bareName(table);
        if (!SqlGuard.ALLOWED_TABLES.contains(name)) {
            return "없는 표다: " + table + " — listTables 결과의 이름을 그대로 넣어라.";
        }
        List<Map<String, Object>> cols = jdbc.queryForList("""
                SELECT LOWER(COLUMN_NAME) AS name, DATA_TYPE AS type, REMARKS AS remarks
                FROM INFORMATION_SCHEMA.COLUMNS
                WHERE TABLE_SCHEMA = 'PUBLIC' AND TABLE_NAME = ?
                ORDER BY ORDINAL_POSITION""", name.toUpperCase(Locale.ROOT));
        StringBuilder sb = new StringBuilder("표 " + name + "\n");
        for (Map<String, Object> c : cols) {
            sb.append("- ").append(c.get("name")).append(" ").append(c.get("type"));
            if (c.get("remarks") != null) sb.append(" : ").append(c.get("remarks"));
            sb.append('\n');
        }
        return sb.toString();
    }

    /** 허락한 표 전부의 설명 (실습 3: 한 번에 프롬프트에 넣기) */
    public String describeAll() {
        StringBuilder sb = new StringBuilder();
        SqlGuard.ALLOWED_TABLES.stream().sorted().forEach(t -> sb.append(describe(t)).append('\n'));
        return sb.toString();
    }

}
