package com.brunosong.springai.gitlab;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 봇이 쓰는 GitLab REST API 만 감싼다.
 *   읽기 : project, mergeRequest, notes, me, openMergeRequests, aiReviewStatus
 *   쓰기 : comment(요약 댓글), commentOnLine(줄 댓글), commitStatus(ai-review 색상)
 * 토큰은 PRIVATE-TOKEN 헤더로 보낸다 (application-local.yaml 의 gitlab.token).
 */
@Slf4j
@Component
public class GitLabApi {

    // ========== GitLab 응답 중 봇이 쓰는 칸만 ==========

    /** 프로젝트. path 는 "그룹/프로젝트" — git fetch 주소를 만들 때 쓴다 */
    public record Project(long id, @JsonProperty("path_with_namespace") String path) {}

    /** MR. diffRefs 가 리뷰할 범위(base..head)다 */
    public record MergeRequest(
            long iid,
            String title,
            String state,                                       // opened, closed, merged
            @JsonProperty("source_branch") String sourceBranch, // 커밋 상태의 ref
            @JsonProperty("target_branch") String targetBranch,
            @JsonProperty("web_url") String webUrl,
            @JsonProperty("diff_refs") DiffRefs diffRefs,
            @JsonProperty("head_pipeline") Pipeline headPipeline) {}   // 없으면 null

    /** MR 의 세 커밋. 줄 댓글을 달 때 세 개 다 필요하다 */
    public record DiffRefs(
            @JsonProperty("base_sha") String baseSha,          // MR 브랜치가 갈라진 지점
            @JsonProperty("start_sha") String startSha,        // 지금 target 브랜치 끝
            @JsonProperty("head_sha") String headSha) {}       // MR 의 마지막 커밋

    /** 파이프라인. sha 는 이 파이프라인이 돈 커밋 */
    public record Pipeline(long id, String sha, String status) {}

    /** MR 에 달린 댓글 하나. system 은 "커밋을 추가했다" 같은 GitLab 자동 기록 */
    public record Note(long id, String body, boolean system,
                       boolean resolvable,          // 줄 댓글(스레드)이면 true
                       Boolean resolved) {}         // Resolve 됐나. 줄 댓글이 아니면 GitLab 이 칸을 안 보낸다 → null

    /** 토큰의 주인 (15-2) */
    public record User(String username) {}

    /** 열린 MR 목록에서 쓰는 칸 (15-2) */
    public record OpenMergeRequest(
            @JsonProperty("project_id") long projectId,
            long iid,
            String sha,              // head 커밋
            boolean draft) {}

    /** 커밋 상태 하나. status 가 ai-review 색상이다: running 🔵, failed 🔴, success 🟢 (15-2) */
    public record CommitStatus(String name, String status, String description) {}

    // ========== 준비 ==========

    private final RestClient http;

    /** me() 결과를 기억해 둔다 */
    private volatile String me;

    public GitLabApi(RestClient.Builder builder,
                     @Value("${gitlab.url}") String url,
                     @Value("${gitlab.token}") String token) {
        this.http = builder.baseUrl(url + "/api/v4")
                .defaultHeader("PRIVATE-TOKEN", token)
                .build();
    }

    // ========== 읽기 ==========

    public Project project(long projectId) {
        return http.get()
                .uri("/projects/{id}", projectId)
                .retrieve()
                .body(Project.class);
    }

    public MergeRequest mergeRequest(long projectId, long iid) {
        return http.get()
                .uri("/projects/{id}/merge_requests/{iid}", projectId, iid)
                .retrieve()
                .body(MergeRequest.class);
    }

    /** MR 의 댓글 전부 (줄 댓글 포함). 한 번에 100개씩, 다음 페이지가 없을 때까지 모은다 */
    public List<Note> notes(long projectId, long iid) {
        List<Note> all = new ArrayList<>();
        int page = 1;
        while (true) {
            ResponseEntity<List<Note>> res = http.get()
                    .uri("/projects/{id}/merge_requests/{iid}/notes?per_page=100&page={page}", projectId, iid, page)
                    .retrieve()
                    .toEntity(new ParameterizedTypeReference<>() {});
            if (res.getBody() != null) all.addAll(res.getBody());

            String next = res.getHeaders().getFirst("X-Next-Page");   // 마지막 페이지면 비어 있다
            if (next == null || next.isBlank()) return all;
            page++;
        }
    }

    /**
     * 이 토큰의 사용자 이름 (그룹 토큰이면 group_27_bot_…). 봇 자신의 댓글을 거르는 데 쓴다. (15-2)
     * 설정에 적지 않고 토큰에게 직접 묻는다 → 토큰을 바꿔도 고칠 게 없다. 처음 한 번만 묻는다.
     */
    public String me() {
        if (me == null) {
            me = http.get().uri("/user").retrieve().body(User.class).username();
        }
        return me;
    }

    /**
     * 토큰이 볼 수 있는 열린 MR 전부 (그룹 토큰이면 그룹 안 모든 프로젝트). 100개까지. (15-2)
     * scope=all 이 없으면 "토큰 주인이 만든 MR" 만 나온다 → 봇에게는 빈 목록.
     */
    public List<OpenMergeRequest> openMergeRequests() {
        return http.get()
                .uri("/merge_requests?scope=all&state=opened&per_page=100")
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    /** 커밋의 ai-review 상태(색상). 없으면 null. GitLab 은 이름마다 마지막 것만 돌려준다 (15-2) */
    public CommitStatus aiReviewStatus(long projectId, String sha) {
        List<CommitStatus> list = http.get()
                .uri("/projects/{id}/repository/commits/{sha}/statuses?name=ai-review", projectId, sha)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        return list == null || list.isEmpty() ? null : list.get(0);
    }

    // ========== 쓰기 ==========

    /** MR 전체에 다는 일반 댓글 */
    public void comment(long projectId, long iid, String body) {
        http.post()
                .uri("/projects/{id}/merge_requests/{iid}/notes", projectId, iid)
                .body(Map.of("body", body))
                .retrieve()
                .toBodilessEntity();
    }

    /**
     * 바뀐 줄에 다는 줄 댓글. 성공하면 true.
     * diff 에 없는 줄을 주면 GitLab 이 400 을 돌려준다 → false (봇 전체를 멈추지 않는다)
     */
    public boolean commentOnLine(long projectId, long iid, DiffRefs refs, String file, int newLine, String body) {
        try {
            http.post()
                    .uri("/projects/{id}/merge_requests/{iid}/discussions", projectId, iid)
                    .body(Map.of("body", body, "position", position(refs, file, newLine)))
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (RestClientResponseException e) {
            log.warn("[gitlab] 줄 댓글 실패 {}:{} → {} {}", file, newLine, e.getStatusCode(), e.getResponseBodyAsString());
            return false;
        }
    }

    /** 줄 댓글의 자리: "이 MR(세 커밋)의 이 파일, 바뀐 뒤 몇 번째 줄" */
    private static Map<String, Object> position(DiffRefs refs, String file, int newLine) {
        return Map.of(
                "position_type", "text",
                "base_sha", refs.baseSha(),
                "start_sha", refs.startSha(),
                "head_sha", refs.headSha(),
                "old_path", file,
                "new_path", file,
                "new_line", newLine);
    }

    /**
     * MR head 커밋에 커밋 상태 "ai-review"(색상)를 단다. failed 면 파이프라인이 실패가 된다 → Merge 버튼 잠김.
     * head 파이프라인(CI)이 있으면 거기에 붙인다 — 따로 만들면 CI 파이프라인이 성공해서 머지가 열린다.
     */
    public void commitStatus(long projectId, MergeRequest mr, String state, String description) {
        String head = mr.diffRefs().headSha();
        Map<String, Object> body = new HashMap<>();
        body.put("name", "ai-review");
        body.put("state", state);                     // running 🔵, success 🟢, failed 🔴
        body.put("description", description);         // 잡 옆에 보이는 한 줄
        body.put("target_url", mr.webUrl());          // 잡을 누르면 갈 곳
        body.put("ref", mr.sourceBranch());
        // push 직후에는 head_pipeline 이 아직 옛 커밋의 파이프라인일 때가 있다 → head 커밋 것일 때만 붙인다
        if (mr.headPipeline() != null && head.equals(mr.headPipeline().sha())) {
            body.put("pipeline_id", mr.headPipeline().id());
        }
        try {
            http.post()
                    .uri("/projects/{id}/statuses/{sha}", projectId, head)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            log.warn("[gitlab] 커밋 상태 실패 {} → {} {}", state, e.getStatusCode(), e.getResponseBodyAsString());
        }
    }
}
