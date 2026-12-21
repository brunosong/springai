package com.brunosong.springai.sql;

import net.sf.jsqlparser.JSQLParserException;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.Statements;
import net.sf.jsqlparser.statement.select.Select;
import net.sf.jsqlparser.util.TablesNamesFinder;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/** 모델에게 허락한 표. 실습 2에서 SQL 검사(check)를 더한다 */
@Component
public class SqlGuard {

    public static final Set<String> ALLOWED_TABLES = Set.of("customers", "products", "orders", "order_items");

    public static class Rejected extends RuntimeException {
        public Rejected(String message) { super(message); }
    }

    /** 통과하면 그대로, 아니면 Rejected */
    public String check(String sql) {
        if (sql == null || sql.isBlank()) throw new Rejected("SQL 이 비어 있다");

        Statements statements;
        try {
            statements = CCJSqlParserUtil.parseStatements(sql);
        } catch (JSQLParserException e) {
            throw new Rejected("SQL 을 읽을 수 없다: " + firstLine(e.getMessage()));
        }
        if (statements.size() != 1) {
            throw new Rejected("문장은 하나만 된다 (지금 " + statements.size() + "개)");
        }
        Statement st = statements.getFirst();
        if (!(st instanceof Select)) {
            throw new Rejected("SELECT 만 된다 (지금 " + st.getClass().getSimpleName() + ")");
        }

        Set<String> tables = new TablesNamesFinder<>().getTables(st).stream()
                .map(SqlGuard::bareName)
                .collect(Collectors.toSet());
        Set<String> notAllowed = tables.stream()
                .filter(t -> !ALLOWED_TABLES.contains(t))
                .collect(Collectors.toSet());
        if (!notAllowed.isEmpty()) {
            throw new Rejected("허락되지 않은 표: " + notAllowed + " (쓸 수 있는 표: " + ALLOWED_TABLES + ")");
        }
        return sql.strip();
    }

    private static String firstLine(String s) {
        if (s == null) return "";
        int nl = s.indexOf('\n');
        return nl < 0 ? s : s.substring(0, nl);
    }

    /** PUBLIC.ORDERS, "orders" → orders */
    static String bareName(String name) {
        String n = name.replace("\"", "").replace("`", "");
        int dot = n.lastIndexOf('.');
        if (dot >= 0) n = n.substring(dot + 1);
        return n.toLowerCase(Locale.ROOT);
    }

}
