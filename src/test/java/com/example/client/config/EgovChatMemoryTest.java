package com.example.client.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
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
