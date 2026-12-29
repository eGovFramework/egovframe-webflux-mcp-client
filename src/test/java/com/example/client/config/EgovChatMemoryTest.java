package com.example.client.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.content.Media;
import org.springframework.util.MimeTypeUtils;

class EgovChatMemoryTest {

    @Test
    void emptyAnswerDoesNotEvictHistoryOrRemoveQuestion() {
        var store = MessageWindowChatMemory.builder().maxMessages(3).build();
        var memory = new EgovChatMemory(store);
        var old = new AssistantMessage("");
        var answer = new AssistantMessage("답변");
        var question = new UserMessage("다음 질문");
        store.add("a", List.of(old, answer));
        memory.add("a", question);
        memory.add("a", new AssistantMessage(" \t\n"));
        memory.add("a", new AssistantMessage(""));
        assertThat(store.get("a")).containsExactly(old, answer, question);
    }

    @Test
    void unansweredQuestionAndRetryStayInTheirOwnSession() {
        var store = MessageWindowChatMemory.builder().build();
        var advisor = new EgovChatClientConfig().messageChatMemoryAdvisor(store);
        var context = Map.<String, Object>of(ChatMemory.CONVERSATION_ID, "a");
        var other = new AssistantMessage("다른 대화의 답변");
        store.add("b", other);

        var first = new UserMessage("첫 질문");
        advisor.before(new ChatClientRequest(new Prompt(first), context), null);
        var empty = new ChatResponse(List.of(new Generation(new AssistantMessage(" "))));
        advisor.after(new ChatClientResponse(empty, context), null);
        assertThat(store.get("a")).containsExactly(first);

        var retry = new UserMessage("다시 질문");
        var answer = new AssistantMessage("정상 답변");
        advisor.before(new ChatClientRequest(new Prompt(retry), context), null);
        advisor.after(new ChatClientResponse(new ChatResponse(List.of(new Generation(answer))), context), null);
        assertThat(store.get("a")).containsExactly(first, retry, answer);
        assertThat(store.get("b")).containsExactly(other);
    }

    @Test
    void retainsToolsAndAttachmentsInMixedResponse() {
        var memory = new EgovChatMemory(MessageWindowChatMemory.builder().build());
        var call = new AssistantMessage.ToolCall("1", "function", "search", "{}");
        var tool = AssistantMessage.builder().content("").toolCalls(List.of(call)).build();
        var media = new Media(MimeTypeUtils.IMAGE_PNG, URI.create("https://example.org/result.png"));
        var image = AssistantMessage.builder().content("").media(List.of(media)).build();
        var answer = new AssistantMessage("  본문\n");
        memory.add("a", List.of(tool, new AssistantMessage(""), image, answer));
        assertThat(memory.get("a")).containsExactly(tool, image, answer);
    }
}
