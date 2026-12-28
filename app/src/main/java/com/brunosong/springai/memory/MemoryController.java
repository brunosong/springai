package com.brunosong.springai.memory;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/memory")
public class MemoryController {

    private final ChatClient gemini;

    private final List<Message> history = new ArrayList<>();   // 주의: 학습용. 아래 주의 참고

    public MemoryController(@Qualifier("geminiChatClient") ChatClient gemini) {
        this.gemini = gemini;
    }

    @GetMapping("/none")
    public String none(@RequestParam String q) {
        return gemini.prompt().user(q).call().content();
    }

    // 직접 기억시키기
    @GetMapping("/manual")
    public String manual(@RequestParam String q) {
        String answer = gemini.prompt()
                .messages(history)     // ① 지금까지의 대화를 먼저 넣고
                .user(q)               // ② 이번 질문
                .call()
                .content();

        history.add(new UserMessage(q));             // ③ 이번 질문 저장
        history.add(new AssistantMessage(answer));   // ④ AI 답 저장
        return answer;
    }

    @GetMapping("/manual/history")
    public List<String> manualHistory() {
        return history.stream()
                .map(m -> m.getMessageType() + ": " + m.getText())
                .toList();
    }
}
