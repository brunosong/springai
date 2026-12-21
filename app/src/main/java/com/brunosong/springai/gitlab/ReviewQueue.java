package com.brunosong.springai.gitlab;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 리뷰·판정 작업을 한 줄로 세운다. 웹훅(컨트롤러)과 주기 점검(MergeGuard)이 같이 쓴다.
 *   - 한 번에 하나씩 (로컬 모델 GPU 하나, 무료 API 한도, 같은 저장소 폴더)
 *   - 같은 MR@커밋은 한 번만 (inFlight)
 *   - 커밋마다 실패 횟수를 센다 (주기 점검이 끝없이 재시도하지 않게)
 */
@Slf4j
@Component
public class ReviewQueue {

    /** 같은 커밋을 자동으로 다시 리뷰하는 최대 횟수. 넘으면 사람이 "ai-review retry" 로 부른다 */
    public static final int MAX_FAILURES = 2;

    private final MrReviewBot bot;
    private final GitLabApi api;

    private final ExecutorService queue = Executors.newSingleThreadExecutor();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();

    /** 큐에 있거나 리뷰 중인 MR@커밋 */
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();

    /** MR@커밋 → 리뷰 실패 횟수 */
    private final Map<String, Integer> failures = new ConcurrentHashMap<>();

    public ReviewQueue(MrReviewBot bot, GitLabApi api) {
        this.bot = bot;
        this.api = api;
    }

    /** 같은 MR 의 같은 커밋인지 가르는 열쇠. 예: "16!2@7c35c40…" (MergeRequestEvent.key() 와 같은 모양) */
    public static String key(long projectId, long iid, String head) {
        return projectId + "!" + iid + "@" + head;
    }

    public boolean busy(String key) {
        return inFlight.contains(key);
    }

    public int failures(String key) {
        return failures.getOrDefault(key, 0);
    }

    // ========== 넣기 ==========

    /** 리뷰를 큐에 넣는다. 같은 key 가 이미 있으면 넣지 않고 false */
    public boolean review(String key, long projectId, long iid, String why) {
        if (!inFlight.add(key)) return false;
        queue.submit(() -> runReview(key, projectId, iid));
        log.info("[queue] 리뷰 넣음: {} ({})", key, why);
        return true;
    }

    /** 사람이 "다시 해 줘" 했을 때. 실패 횟수를 지우고 넣는다 */
    public boolean retry(String key, long projectId, long iid, String why) {
        failures.remove(key);
        return review(key, projectId, iid, why);
    }

    /** 판정만 큐에 넣는다. delaySeconds 뒤에 넣는다 (답글과 Resolve 가 둘 다 반영될 시간) */
    public void judge(String key, long projectId, long iid, String head, int delaySeconds, String why) {
        timer.schedule(() -> queue.submit(() -> runJudge(key, projectId, iid, head)),
                delaySeconds, TimeUnit.SECONDS);
        log.info("[queue] {}초 뒤 판정: {} ({})", delaySeconds, key, why);
    }

    // ========== 큐 스레드에서 도는 것 ==========

    private void runReview(String key, long projectId, long iid) {
        try {
            MrReviewBot.Result r = bot.review(projectId, iid, false);
            failures.remove(key);
            log.info("[queue] {} → {} {}", key, r.status(), r.reason() == null ? "" : r.reason());
        } catch (Exception e) {
            int n = failures.merge(key, 1, Integer::sum);
            log.error("[queue] {} 리뷰 실패 ({}번째)", key, n, e);
            tellFailure(projectId, iid, e, n);
        } finally {
            inFlight.remove(key);   // 끝나면(실패해도) 같은 커밋을 다시 받을 수 있게
        }
    }

    private void runJudge(String key, long projectId, long iid, String head) {
        if (inFlight.contains(key)) {
            log.info("[queue] {} 리뷰가 아직 안 끝났다 → 판정은 리뷰 끝에 맡긴다", key);
            return;
        }
        try {
            bot.judge(projectId, iid, head);
        } catch (Exception e) {
            log.warn("[queue] {} 판정 실패: {}", key, e.toString());
        }
    }

    /** 실패도 MR 에 알린다. 자동 재시도가 남았는지도 같이 */
    private void tellFailure(long projectId, long iid, Exception e, int n) {
        String why = rootCause(e).getClass().getSimpleName();
        String next = n < MAX_FAILURES
                ? "몇 분 안에 자동으로 다시 시도합니다."
                : "자동 재시도를 멈췄습니다. 다시 하려면 이 MR 에 `ai-review retry` 라고 댓글을 달아 주세요.";
        try {
            api.comment(projectId, iid, "🤖 AI 리뷰를 하지 못했습니다 (`" + why + "`, " + n + "번째). " + next);
        } catch (Exception ignored) {
            // 댓글마저 실패하면 로그만 남는다
        }
    }

    private static Throwable rootCause(Throwable t) {
        while (t.getCause() != null) t = t.getCause();
        return t;
    }

    @PreDestroy
    void shutdown() {
        timer.shutdownNow();
        queue.shutdownNow();
    }
}
