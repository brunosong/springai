package com.brunosong.springai.research;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 보고서의 [번호] 인용을 코드로 검사한다. 모델에게 "잘 달았니?" 묻지 않는다. */
public class CitationChecker {

    // [3]  [1, 2]  [1][2] 모두 잡는다. 번호는 4자리까지만 (말도 안 되는 큰 수에서 숫자 변환이 터지지 않게)
    static final Pattern CITE = Pattern.compile("\\[(\\d{1,4}(?:\\s*,\\s*\\d{1,4})*)]");

    private CitationChecker() {}

    /**
     * @param invalid  없는 번호를 인용함 (지어낸 출처)
     * @param uncited  인용이 하나도 없는 줄 (앞 60자)
     * @param unused   한 번도 인용되지 않은 출처 번호
     */
    public record Result(Set<Integer> invalid, List<String> uncited, Set<Integer> unused) {
        public boolean ok() {
            return invalid.isEmpty() && uncited.isEmpty();
        }
    }

    public static Result check(String report, int sourceCount) {
        Set<Integer> used = new TreeSet<>();
        Set<Integer> invalid = new TreeSet<>();
        List<String> uncited = new ArrayList<>();

        // 한 줄씩 본다. 모델은 문단 사이에 빈 줄을 넣기도 하고 안 넣기도 해서, 빈 줄로 문단을 나누면 흔들린다.
        boolean inLimits = false;   // "## 한계" 절은 "노트로 답 못 한 것"이라 인용이 없는 게 맞다
        for (String line : report.split("\\n")) {
            String body = line.strip();
            if (body.startsWith("#")) {             // 제목 줄은 인용 대상이 아니다
                inLimits = body.contains("한계");
                continue;
            }
            if (body.isEmpty() || inLimits) continue;

            boolean any = false;
            Matcher m = CITE.matcher(body);
            while (m.find()) {
                any = true;
                for (String n : m.group(1).split(",")) {
                    int no = Integer.parseInt(n.strip());
                    if (no >= 1 && no <= sourceCount) used.add(no);
                    else invalid.add(no);
                }
            }
            if (!any) uncited.add(body.length() <= 60 ? body : body.substring(0, 60) + "…");
        }

        Set<Integer> unused = new TreeSet<>();
        for (int i = 1; i <= sourceCount; i++) {
            if (!used.contains(i)) unused.add(i);
        }
        return new Result(invalid, uncited, unused);
    }

    /** 문장 하나에 달린 인용 번호들 */
    public static List<Integer> numbersIn(String sentence) {
        List<Integer> result = new ArrayList<>();
        Matcher m = CITE.matcher(sentence);
        while (m.find()) {
            Arrays.stream(m.group(1).split(","))
                    .map(String::strip)
                    .map(Integer::parseInt)
                    .forEach(result::add);
        }
        return result;
    }
}
