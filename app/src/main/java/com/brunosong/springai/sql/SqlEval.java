package com.brunosong.springai.sql;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** 실행 정확도: 정답 SQL 과 모델 SQL 의 결과가 같은가 */
public class SqlEval {

    private SqlEval() {}

    public record Case(String question, String goldSql) {}

    public static final List<Case> CASES = List.of(
            new Case("서울에 사는 고객은 몇 명이야?",
                    "SELECT COUNT(*) FROM customers WHERE city = '서울'"),
            new Case("배송 완료된 주문은 몇 건이야?",
                    "SELECT COUNT(*) FROM orders WHERE status = 'DELIVERED'"),
            new Case("가장 비싼 상품 이름이 뭐야?",
                    "SELECT name FROM products ORDER BY price DESC LIMIT 1"),
            new Case("분류별 상품 수를 알려 줘",
                    "SELECT category, COUNT(*) FROM products GROUP BY category"),
            new Case("주문을 취소한 적이 있는 고객 이름을 알려 줘",
                    "SELECT DISTINCT c.name FROM customers c JOIN orders o ON o.customer_id = c.id WHERE o.status = 'CANCELLED'"),
            new Case("2026년 9월에 들어온 주문은 몇 건이야?",
                    "SELECT COUNT(*) FROM orders WHERE ordered_at BETWEEN DATE '2026-09-01' AND DATE '2026-09-30'"),
            new Case("아직 한 번도 주문하지 않은 고객은 누구야?",
                    "SELECT name FROM customers c WHERE NOT EXISTS (SELECT 1 FROM orders o WHERE o.customer_id = c.id)"),
            new Case("취소된 주문을 빼고 전체 매출은 얼마야?",
                    "SELECT SUM(i.quantity * i.unit_price) FROM order_items i JOIN orders o ON o.id = i.order_id WHERE o.status <> 'CANCELLED'"),
            new Case("취소된 주문을 빼고 매출이 가장 큰 고객은 누구야?",
                    "SELECT c.name FROM customers c JOIN orders o ON o.customer_id = c.id JOIN order_items i ON i.order_id = o.id "
                            + "WHERE o.status <> 'CANCELLED' GROUP BY c.id, c.name ORDER BY SUM(i.quantity * i.unit_price) DESC LIMIT 1"),
            new Case("모니터는 지금까지 몇 대 팔렸어? 취소된 주문은 빼고",
                    "SELECT SUM(i.quantity) FROM order_items i JOIN orders o ON o.id = i.order_id JOIN products p ON p.id = i.product_id "
                            + "WHERE p.category = '모니터' AND o.status <> 'CANCELLED'")
    );

    /**
     * 두 결과가 같은가. 줄 순서와 열 이름은 보지 않는다.
     * 한 줄 안의 값도 순서 없이 비교한다 (SELECT name, cnt 와 SELECT cnt, name 을 같게 본다).
     */
    public static boolean sameResult(QueryResult gold, QueryResult got) {
        return canonical(gold).equals(canonical(got));
    }

    private static List<String> canonical(QueryResult r) {
        List<String> rows = new ArrayList<>();
        for (List<Object> row : r.rows()) {
            rows.add(row.stream().map(SqlEval::value).sorted().toList().toString());
        }
        rows.sort(null);
        return rows;
    }

    private static String value(Object v) {
        if (v instanceof Number n) return new BigDecimal(n.toString()).stripTrailingZeros().toPlainString();
        return String.valueOf(v);
    }
}
