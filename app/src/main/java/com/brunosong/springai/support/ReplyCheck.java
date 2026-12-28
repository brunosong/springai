package com.brunosong.springai.support;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 상담 답 검사: 인용한 규정을 정말 찾아봤나 */
public class ReplyCheck {

    // [R2] 도, [R2, R3] 도 읽는다
    private static final Pattern CITE = Pattern.compile("\\[(R\\d+(?:\\s*,\\s*R\\d+)*)]");

    private ReplyCheck() {
    }

    public static Set<String> cited(String answer) {
        Set<String> ids = new LinkedHashSet<>();
        Matcher m = CITE.matcher(answer);
        while (m.find()) {
            for (String id : m.group(1).split(",")) ids.add(id.strip());
        }
        return ids;
    }

    /** 통과하면 null, 아니면 이유 */
    public static String problem(String answer, SupportTools tools) {
        if (answer == null || answer.isBlank()) {
            return "답이 비었다";
        }
        Set<String> unseen = new LinkedHashSet<>(cited(answer));
        unseen.removeAll(tools.seenPolicies());
        if (!unseen.isEmpty()) {
            return "찾아보지 않은 규정을 인용했다: " + unseen;
        }
        return null;
    }
}
