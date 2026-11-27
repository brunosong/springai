package com.brunosong.springai.gitlab;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * GitLab "Note Hook"(댓글 웹훅) 본문 중 봇이 쓰는 칸만 옮긴 것. (15-2)
 * MR 웹훅과 모양이 달라서 MergeRequestEvent 로 받으면 안 된다 (object_attributes 에 iid 가 없다).
 * 빠질 수 있는 칸은 기본형으로 받지 않는다 (Jackson 3 은 null → 기본형이면 실패).
 *
 * <pre>
 * {
 *   "object_kind": "note",
 *   "user": { "username": "gitlab-jenkins" },
 *   "project": { "id": 16 },
 *   "object_attributes": { "noteable_type": "MergeRequest", "note": "고쳤습니다", "system": false },
 *   "merge_request": { "iid": 2, "state": "opened", "last_commit": { "id": "7c35c406…" } }
 * }
 * </pre>
 */
public record NoteEvent(
        @JsonProperty("object_kind") String objectKind,
        User user,
        Project project,
        @JsonProperty("object_attributes") Attributes attributes,
        @JsonProperty("merge_request") MergeRequest mergeRequest) {   // MR 댓글이 아니면 null

    // ========== 본문의 칸들 ==========

    public record User(String username) {}

    public record Project(long id) {}

    public record Attributes(
            @JsonProperty("noteable_type") String noteableType,   // MergeRequest, Issue, Commit, Snippet
            String note,                                          // 댓글 본문
            Boolean system) {}                                    // GitLab 자동 기록이면 true

    public record MergeRequest(
            long iid,
            String state,                                         // opened, closed, merged
            @JsonProperty("last_commit") Commit lastCommit) {}

    public record Commit(String id) {}

    // ========== 판정할지 거르기 ==========

    /** 사람이 리뷰를 다시 부르는 명령. "/" 로 시작하면 GitLab 퀵 액션으로 읽힐 수 있어 피한다 */
    public static final String RETRY = "ai-review retry";

    /**
     * 판정할 댓글이 아니면 그 이유, 판정할 거면 null.
     * 댓글 "내용"은 보지 않는다 — 판정은 Resolve 여부만 센다. (예외: RETRY 명령)
     */
    public String skipReason(String botName) {
        if (attributes == null || project == null || mergeRequest == null
                || !"MergeRequest".equals(attributes.noteableType())) {
            return "MR 댓글이 아니다";
        }
        if (Boolean.TRUE.equals(attributes.system())) {
            return "GitLab 자동 기록이다";
        }
        if (user != null && botName.equals(user.username())) {
            return "봇이 단 댓글이다";          // 안 거르면 리뷰 도중에 판정이 돈다
        }
        if (!"opened".equals(mergeRequest.state())) {
            return "열린 MR 이 아니다 (" + mergeRequest.state() + ")";
        }
        return null;
    }

    public boolean isRetry() {
        return attributes.note() != null && attributes.note().strip().equalsIgnoreCase(RETRY);
    }

    // ========== 같은 커밋 가르기 ==========

    public String head() {
        return mergeRequest.lastCommit() == null ? "?" : mergeRequest.lastCommit().id();
    }

    public String key() {
        return ReviewQueue.key(project.id(), mergeRequest.iid(), head());
    }
}
