package com.brunosong.springai.support;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** 고객이 친 글에서 개인정보를 가린다. 모델, 기억, 로그보다 먼저 부른다 */
public final class PiiMasker {

    // 긴 규칙부터. 짧은 규칙이 긴 번호의 일부를 먼저 바꾸지 않게
    private static final Map<String, Pattern> RULES = new LinkedHashMap<>();

    static {
        RULES.put("[카드번호]", Pattern.compile("(?<!\\d)\\d{4}[- ]?\\d{4}[- ]?\\d{4}[- ]?\\d{4}(?!\\d)"));
        RULES.put("[주민번호]", Pattern.compile("(?<!\\d)\\d{6}[- ]?[1-8]\\d{6}(?!\\d)"));
        RULES.put("[전화번호]", Pattern.compile("(?<!\\d)01\\d[- ]?\\d{3,4}[- ]?\\d{4}(?!\\d)"));
        RULES.put("[이메일]", Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"));
    }

    private PiiMasker() {
    }

    public static String mask(String text) {
        String out = text;
        for (var rule : RULES.entrySet()) {
            out = rule.getValue().matcher(out).replaceAll(rule.getKey());
        }
        return out;
    }
}
