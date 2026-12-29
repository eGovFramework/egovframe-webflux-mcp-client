package com.example.client.config;

import java.util.List;

import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.util.StringUtils;

/** 스트림을 합친 뒤 새로 저장하는 답변만 검사한다. 기존 이력은 바꾸지 않는다. */
record EgovChatMemory(ChatMemory delegate) implements ChatMemory {

    @Override
    public void add(String conversationId, List<Message> messages) {
        if (messages.size() == 1) {
            if (!isEmptyAnswer(messages.get(0))) delegate.add(conversationId, messages);
            return;
        }
        List<Message> kept = messages.stream().filter(m -> !isEmptyAnswer(m)).toList();
        if (!kept.isEmpty()) delegate.add(conversationId, kept);
    }

    private static boolean isEmptyAnswer(Message message) {
        return message instanceof AssistantMessage answer && !StringUtils.hasText(answer.getText())
                && !answer.hasToolCalls() && answer.getMedia().isEmpty();
    }

    @Override
    public List<Message> get(String conversationId) {
        return delegate.get(conversationId);
    }

    @Override
    public void clear(String conversationId) {
        delegate.clear(conversationId);
    }
}
