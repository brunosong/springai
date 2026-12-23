package com.brunosong.springai.sql;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 답에 나온 숫자가 쿼리 결과(또는 질문)에 있는 숫자인지 센다 */
public class NumberCheck {

    private static final Pattern NUMBER = Pattern.compile("\\d[\\d,]*(\\.\\d+)?");

    private NumberCheck() {}

    /** 답에는 있는데 결과 질문 어디에도 없는 숫자 */
    public static List<String> unsupported(String answer, String question, QueryResult result) {
        Set<String> known = new HashSet<>(numbersOfCell(question));
        known.add(String.valueOf(result.rows().size()));          // "3명" 처럼 줄 수를 말하는 경우

        for (List<Object> row : result.rows()) {
            for (Object cell : row) known.addAll(numbersOfCell(cell));
        }
        List<String> out = new ArrayList<>();
        for (String n : numbersIn(answer)) {
            if (!known.contains(n) && !out.contains(n)) out.add(n);
        }
        return out;
    }

    static List<String> numbersIn(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        Matcher m = NUMBER.matcher(text);
        while (m.find()) out.add(plain(m.group().replace(",", "")));
        return out;
    }

    private static Set<String> numbersOfCell(Object cell) {
        Set<String> out = new HashSet<>();
        if (cell == null) return out;
        if (cell instanceof Number n) {
            out.add(plain(n.toString()));
        } else if (cell instanceof java.sql.Date d) {
            out.addAll(dateParts(d.toLocalDate()));
        } else if (cell instanceof LocalDate d) {
            out.addAll(dateParts(d));
        } else {
            out.addAll(numbersIn(cell.toString()));                // 글자 안의 숫자 ("울트라북 14")
        }
        return out;
    }

    private static List<String> dateParts(LocalDate d) {
        return List.of(String.valueOf(d.getYear()), String.valueOf(d.getMonthValue()), String.valueOf(d.getDayOfMonth()));
    }

    /** 1590000.00 → 1590000, 007 → 7 */
    private static String plain(String n) {
        try {
            return new BigDecimal(n).stripTrailingZeros().toPlainString();
        } catch (NumberFormatException e) {
            return n;
        }
    }
}
