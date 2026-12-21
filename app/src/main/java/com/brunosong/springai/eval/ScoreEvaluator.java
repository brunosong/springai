package com.brunosong.springai.eval;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.evaluation.EvaluationRequest;
import org.springframework.ai.evaluation.EvaluationResponse;
import org.springframework.ai.evaluation.Evaluator;

import java.util.Map;

/**
 * 1~5점과 이유를 주는 평가기. 4점 이상이면 합격.
 */
public class ScoreEvaluator implements Evaluator {

    record Grade(int score, String reason) {}

    private final ChatClient judge;

    public ScoreEvaluator(ChatClient.Builder judgeBuilder) {
        this.judge = judgeBuilder.build();
    }

    @Override
    public EvaluationResponse evaluate(EvaluationRequest req) {
        Grade g = judge.prompt()
                .system("""
                        너는 고객센터 답변 채점관이다. 아래 기준으로 1~5점을 준다.
                        5: 문서 내용만으로 질문에 정확하고 빠짐없이 답했다
                        4: 정확하지만 조금 빠지거나 군더더기가 있다
                        3: 일부만 맞다
                        2: 문서에 없는 내용을 지어냈거나 질문과 어긋난다
                        1: 틀렸거나 엉뚱하다
                        문서에 답이 없을 때 "모른다"고 답했다면 5점이다.
                        reason 은 한국어 한두 문장으로 쓴다.
                        """)
                .user(u -> u.text("""
                        질문: {question}

                        문서:
                        {documents}

                        답: {answer}
                        """)
                        .param("question", req.getUserText())
                        .param("documents", doGetSupportingData(req))   // Evaluator 기본 메서드: 문서 텍스트를 줄바꿈으로 합침
                        .param("answer", req.getResponseContent()))
                .call()
                .entity(Grade.class);

        return new EvaluationResponse(
                g.score() >= 4,               // 합격선
                g.score() / 5f,               // 0.2 ~ 1.0
                g.reason(),                   // feedback
                Map.of("score", g.score()));
    }
}
