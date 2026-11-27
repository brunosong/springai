package com.brunosong.springai.gitlab;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

/**
 * GitLab 웹훅을 받아 ReviewQueue 에 넣는다. 받기·토큰 검사·거르기만 하고, 큐·중복·실패 처리는 ReviewQueue 가 한다.
 *   POST /gitlab/webhook (Merge Request Hook) : 리뷰
 *   POST /gitlab/webhook (Note Hook)          : 댓글 → 5초 뒤 판정 / "ai-review retry" → 리뷰 다시 (15-2)
 *   GET  /gitlab/review  : 사람이 손으로 돌려 본다 (기본 dry-run)
 *   POST /gitlab/judge   : 사람이 손으로 판정 (15-1, 지금은 확인용)
 */
@Slf4j
@RestController
@RequestMapping("/gitlab")
public class GitLabWebhookController {

    private final MrReviewBot bot;
    private final GitLabApi api;
    private final ReviewQueue queue;
    private final byte[] secret;

    public GitLabWebhookController(MrReviewBot bot, GitLabApi api, ReviewQueue queue,
                                   @Value("${gitlab.webhook-secret}") String secret) {
        this.bot = bot;
        this.api = api;
        this.queue = queue;
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    // ========== MR 웹훅 — push · 열기 → 리뷰 ==========

    /** GitLab 은 10초 안에 답을 기다린다 → 리뷰는 큐에 넣고 바로 202 를 돌려준다 */
    @PostMapping("/webhook")
    public ResponseEntity<Map<String, Object>> webhook(
            @RequestHeader(value = "X-Gitlab-Token", required = false) String token,
            @RequestHeader(value = "X-Gitlab-Event", required = false) String event,
            @RequestBody MergeRequestEvent body) {

        // 검사 1. 진짜 GitLab 이 보낸 건지
        if (!isFromGitLab(token)) {
            log.warn("[webhook] 토큰이 맞지 않는 요청을 거절했다");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("status", "rejected"));
        }

        // 검사 2. 리뷰할 이벤트인지 — 코드로 거른다 (LLM 0번)
        String skip = "Merge Request Hook".equals(event) ? body.skipReason() : "MR 이벤트가 아니다 (" + event + ")";
        if (skip != null) {
            log.info("[webhook] 건너뜀: {}", skip);
            return ignored(skip);
        }

        // 검사 3 + 큐에 넣기 — 같은 MR@커밋이 이미 있으면 ReviewQueue 가 false 를 돌려준다
        String key = body.key();
        String who = body.attributes().action() + " by " + body.user().username();
        if (!queue.review(key, body.project().id(), body.attributes().iid(), who)) {
            log.info("[webhook] 건너뜀: 이미 큐에 있다 ({})", key);
            return ignored("이미 큐에 있다");
        }
        log.info("[webhook] 큐에 넣음: {} ({})", key, who);
        return ResponseEntity.accepted().body(Map.of("status", "queued", "key", key));
    }

    // ========== 댓글 웹훅 — 답글 → 다시 판정 (15-2) ==========

    /**
     * 같은 주소, 헤더만 다른 입구. Spring 은 조건이 더 구체적인 이쪽으로 Note Hook 을 보낸다.
     * 댓글 내용은 보지 않고 "다시 세 봐" 신호로만 쓴다. (Resolve 만 누르면 웹훅이 안 온다 → MergeGuard 가 잡는다)
     */
    @PostMapping(value = "/webhook", headers = "X-Gitlab-Event=Note Hook")
    public ResponseEntity<Map<String, Object>> noteHook(
            @RequestHeader(value = "X-Gitlab-Token", required = false) String token,
            @RequestBody NoteEvent body) {

        if (!isFromGitLab(token)) {
            log.warn("[webhook] 토큰이 맞지 않는 요청을 거절했다");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("status", "rejected"));
        }

        // 이슈 댓글, GitLab 자동 기록, 봇 자신의 댓글, 닫힌 MR 은 거른다
        String skip = body.skipReason(api.me());
        if (skip != null) {
            log.info("[webhook] 댓글 건너뜀: {}", skip);
            return ignored(skip);
        }

        long projectId = body.project().id();
        long iid = body.mergeRequest().iid();
        String key = body.key();

        // 실습 4: 사람이 "ai-review retry" 라고 쓰면 실패 횟수를 지우고 리뷰를 다시 넣는다
        if (body.isRetry()) {
            boolean added = queue.retry(key, projectId, iid, "retry 댓글 by " + body.user().username());
            return ResponseEntity.accepted().body(Map.of("status", added ? "queued" : "already-queued", "key", key));
        }

        if (queue.busy(key)) {
            log.info("[webhook] 댓글 건너뜀: 리뷰 중이다 → 리뷰 끝에 판정한다 ({})", key);
            return ignored("리뷰 중이다");
        }
        // 5초 뒤: "답글 + Resolve" 를 같이 했을 때 Resolve 가 반영될 시간
        queue.judge(key, projectId, iid, body.head(), 5, "댓글 by " + body.user().username());
        return ResponseEntity.accepted().body(Map.of("status", "judge-queued", "key", key));
    }

    // ========== 공통 ==========

    /** 웹훅에 설정한 비밀 값과 비교. 시간 차로 값을 추측하지 못하게 MessageDigest.isEqual 을 쓴다 */
    private boolean isFromGitLab(String token) {
        return token != null && MessageDigest.isEqual(secret, token.getBytes(StandardCharsets.UTF_8));
    }

    private static ResponseEntity<Map<String, Object>> ignored(String reason) {
        return ResponseEntity.ok(Map.of("status", "ignored", "reason", reason));
    }

    // ========== 손으로 돌려 보기 ==========

    /** 웹훅 없이 손으로 돌려 보기. 기본은 dry-run(GitLab 에 아무것도 안 쓴다), 끝날 때까지 기다린다 */
    @GetMapping("/review")
    public MrReviewBot.Result review(@RequestParam long project, @RequestParam long mr,
                                     @RequestParam(defaultValue = "true") boolean dryRun) {
        return bot.review(project, mr, dryRun);
    }

    /** 손으로 판정. 15-2 부터는 댓글 웹훅·주기 점검이 대신 하지만 확인용으로 남겨 둔다 */
    @PostMapping("/judge")
    public Map<String, Object> judge(@RequestParam long project, @RequestParam long mr) {
        String head = api.mergeRequest(project, mr).diffRefs().headSha();
        return Map.of("openHigh", bot.judge(project, mr, head));
    }
}
