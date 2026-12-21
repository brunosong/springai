package com.brunosong.springai.gitlab;

import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 주기 점검 (안전망). (15-2)
 * 웹훅이 안 오거나(Resolve 만 누름), 받았다가 잃어버려도(재시작·실패) 몇 분 안에 바로잡는다.
 *
 * 열린 MR 마다 head 커밋의 ai-review 상태(색상)를 보고:
 *   failed  (🔴) → 판정 다시 (사람이 Resolve 했을 수 있다)
 *   running (🔵) → 리뷰 중이 아닌데 running 이면 멈춘 것 → 리뷰 다시
 *   없음         → 웹훅을 놓쳤다 → 리뷰
 *   success (🟢) → 할 일 없음
 *
 * LLM 은 부르지 않는다. 리뷰를 "큐에 넣기"만 한다.
 */
@Slf4j
@Component
public class MergeGuard {

    private final GitLabApi api;
    private final ReviewQueue queue;

    public MergeGuard(GitLabApi api, ReviewQueue queue) {
        this.api = api;
        this.queue = queue;
    }

    /** 앱이 뜨고 30초 뒤 처음, 그 뒤로는 앞 점검이 끝나고 2분마다 (fixedDelay → 겹치지 않는다) */
    //@Scheduled(initialDelayString = "PT30S", fixedDelayString = "${gitlab.guard-interval:PT2M}")
    public void sweep() {
        List<GitLabApi.OpenMergeRequest> mrs;
        try {
            mrs = api.openMergeRequests();
        } catch (Exception e) {
            log.warn("[guard] 열린 MR 목록을 못 받았다: {}", e.toString());
            return;
        }
        log.debug("[guard] 열린 MR {}개 점검", mrs.size());

        for (GitLabApi.OpenMergeRequest mr : mrs) {
            try {
                check(mr);
            } catch (Exception e) {
                log.warn("[guard] {}!{} 점검 실패: {}", mr.projectId(), mr.iid(), e.toString());   // 하나가 실패해도 나머지는 본다
            }
        }
    }

    private void check(GitLabApi.OpenMergeRequest mr) {
        if (mr.draft()) return;                                          // Draft(작업 중인 초안) MR 은 건너뛴다
        String key = ReviewQueue.key(mr.projectId(), mr.iid(), mr.sha());
        if (queue.busy(key)) return;                                     // 리뷰 중 → 리뷰 끝에 판정한다

        GitLabApi.CommitStatus st = api.aiReviewStatus(mr.projectId(), mr.sha());
        String status = st == null ? "none" : st.status();

        switch (status) {
            case "failed" -> queue.judge(key, mr.projectId(), mr.iid(), mr.sha(), 0, "점검: 🔴 다시 세기");
            case "none", "running", "pending" -> {
                if (queue.failures(key) >= ReviewQueue.MAX_FAILURES) return;   // 실습 4: 사람에게 맡긴다
                log.info("[guard] {} ai-review {} 인데 리뷰 중이 아니다 → 리뷰", key, status);
                queue.review(key, mr.projectId(), mr.iid(), "점검: ai-review " + status);
            }
            default -> { }                                               // success, canceled
        }
    }
}
