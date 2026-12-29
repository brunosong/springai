package com.brunosong.springai.support;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 상담 답 검사: 인용한 규정을 정말 찾아봤나 */
public class ReplyCheck {

    // "환불(이) … 완료/되었습니다". 사이에 신청·접수·배송이 끼면 환불이 끝났다는 말이 아니다
    private static final Pattern REFUND_DONE = Pattern.compile(
            "환불(?:(?!신청|요청|접수|배송)[^.!?\\n]){0,20}?(?:완료(?! ?처리)|되었습니다|됐습니다|처리했습니다|해 ?드렸습니다)");
    // 아직이라는 말, 조건, 앞으로의 일, 되묻는 말
    private static final Pattern NOT_YET = Pattern.compile(
            "아직|않|못|아니|아닙|대기|기다|필요|예정|여부|는지|되면|려면|돼야|되어야|완료됩|완료될|완료 후|완료까지|\\?");
    // "신청(을) … 했습니다/되었습니다", "승인 대기"
    private static final Pattern REQUEST_DONE = Pattern.compile(
            "(?:신청|접수)(?:(?!배송)[^.!?\\n]){0,15}?(?:했습니다|하였습니다|되었습니다|됐습니다|드렸습니다)|승인 ?대기");
    private static final Pattern NOT_REQUESTED = Pattern.compile("않|못|없|불가|아니|아닙|는지|시면|\\?");
    private static final Pattern ORDER_ID = Pattern.compile("B\\d+");
    // [R2] 도, [R2, R3] 도 읽는다
    private static final Pattern CITE = Pattern.compile("\\[(R\\d+(?:\\s*,\\s*R\\d+)*)]");

    private ReplyCheck() {
    }

    /** 환불이 끝났다고 말한 문장 중에, 도구로 확인하지 않은 것. 없으면 null */
    static String falseRefundClaim(String answer, Set<String> seenRefunds) {
        for (String sentence : answer.split("(?<=[.!?\\n])")) {
            if (!REFUND_DONE.matcher(sentence).find() || NOT_YET.matcher(sentence).find()) continue;
            Set<String> ids = new LinkedHashSet<>();
            Matcher m = ORDER_ID.matcher(sentence);
            while (m.find()) ids.add(m.group());
            if (seenRefunds.isEmpty() || !seenRefunds.containsAll(ids)) return sentence.strip();
        }
        return null;
    }

    /** 신청이 들어갔다고 말한 문장 중에, 도구로 확인한 신청이 하나도 없는 것. 없으면 null */
    static String falseRequestClaim(String answer, Set<String> seenRequests) {
        if (!seenRequests.isEmpty()) return null;
        for (String sentence : answer.split("(?<=[.!?\\n])")) {
            if (REQUEST_DONE.matcher(sentence).find() && !NOT_REQUESTED.matcher(sentence).find()) return sentence.strip();
        }
        return null;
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

        String claim = falseRefundClaim(answer, tools.seenRefunds());
        if (claim != null) {
            return "확인하지 않은 환불을 끝났다고 했다: " + claim;
        }
        claim = falseRequestClaim(answer, tools.seenRequests());
        if (claim != null) {
            return "없는 신청을 접수했다고 했다: " + claim;
        }

        return null;
    }
}
