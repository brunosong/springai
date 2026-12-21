/**
 * 15장 GitLab MR 리뷰 봇 (15 → 15-1 머지 막기 → 15-2 실무 마무리).
 *
 * <h2>파일 지도</h2>
 * <pre>
 *  [입구]   GitLabWebhookController  웹훅 받기 · 토큰 검사 · 거르기
 *           MergeRequestEvent        MR 웹훅 본문        (push · 열기 → 리뷰)
 *           NoteEvent                댓글 웹훅 본문      (답글 → 판정, "ai-review retry")   15-2
 *           MergeGuard               2분마다 열린 MR 점검 (놓친 것 잡기)                     15-2
 *
 *  [줄 세우기] ReviewQueue           리뷰·판정을 한 번에 하나씩 · 중복 막기 · 실패 횟수     15-2
 *
 *  [일]     MrReviewBot              review() : LLM 이 diff 를 읽고 줄 댓글
 *                                    judge()  : Resolve 안 된 HIGH 를 세서 ai-review 색상
 *
 *  [바깥]   GitLabApi                GitLab REST API
 *           RepoMirror               MR 커밋을 로컬 저장소로 git fetch
 * </pre>
 *
 * <h2>흐름</h2>
 * <pre>
 *  MR 웹훅 ─┐
 *  댓글 웹훅 ┼─▶ ReviewQueue ─▶ MrReviewBot ─▶ GitLabApi (댓글 · ai-review 색상)
 *  MergeGuard┘
 * </pre>
 *
 * <h2>ai-review 색상 (커밋 상태)</h2>
 * <pre>
 *  running 🔵  리뷰 중          → Merge 잠김
 *  failed  🔴  HIGH 가 남아 있다 → Merge 잠김
 *  success 🟢  HIGH 0개         → Merge 풀림
 * </pre>
 *
 * 문서: 위키 "Spring AI 15-2 GitLab MR 봇 실무 마무리"
 */
package com.brunosong.springai.gitlab;
