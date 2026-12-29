package com.example.client.service.impl;

import com.example.client.dto.ChatSessionDto;
import com.example.client.entity.ChatSessionEntity;
import com.example.client.repository.ChatSessionRepository;
import com.example.client.service.EgovChatSessionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.egovframe.rte.fdl.cmmn.EgovAbstractServiceImpl;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class EgovChatSessionServiceImpl extends EgovAbstractServiceImpl implements EgovChatSessionService {

    private final ChatSessionRepository chatSessionRepository;
    private final ChatMemory chatMemory;

    @Override
    public ChatSessionDto createNewSession() {
        String sessionId = "session_" + System.currentTimeMillis() + "_" + UUID.randomUUID().toString().substring(0, 8);
        LocalDateTime now = LocalDateTime.now();

        ChatSessionEntity entity = new ChatSessionEntity();
        entity.setSessionId(sessionId);
        entity.setTitle("새 채팅");
        entity.setCreatedAt(now);
        entity.setLastMessageAt(now);

        chatSessionRepository.save(entity);

        log.debug("새 채팅 세션 생성: {}", sessionId);
        return new ChatSessionDto(sessionId, "새 채팅", now);
    }

    @Override
    public List<ChatSessionDto> getAllSessions() {
        List<ChatSessionEntity> entities = chatSessionRepository.findAllOrderByLastMessageAtDesc();

        return entities.stream()
                .map(entity -> new ChatSessionDto(
                        entity.getSessionId(),
                        entity.getTitle(),
                        entity.getCreatedAt(),
                        entity.getLastMessageAt()))
                .toList();
    }

    @Override
    public ChatSessionDto getSession(String sessionId) {
        return chatSessionRepository.findById(sessionId)
                .map(entity -> new ChatSessionDto(
                        entity.getSessionId(),
                        entity.getTitle(),
                        entity.getCreatedAt(),
                        entity.getLastMessageAt()))
                .orElse(null);
    }

    @Override
    public boolean sessionExists(String sessionId) {
        return chatSessionRepository.existsBySessionId(sessionId);
    }

    @Override
    public List<Message> getSessionMessages(String sessionId) {
        try {
            List<Message> all = chatMemory.get(sessionId);
            // UI에는 사용자/어시스턴트 메시지만 노출 (System 등 내부 메시지는 제외)
            //
            // 지시문을 걸러내는 처리는 없다. RAG 지시문은 EgovRagGuidanceAdvisor 가 붙이는데,
            // 그보다 먼저 실행되는 MessageChatMemoryAdvisor 가 저장을 이미 끝내므로 이력의
            // user 메시지는 사용자가 친 그대로다.
            return all.stream()
                    .filter(m -> (m instanceof UserMessage) || (m instanceof AssistantMessage))
                    .collect(Collectors.toList());
        } catch (Exception e) {
            log.warn("세션 {} 메시지 조회 실패: {}", sessionId, e.getMessage());
            return new ArrayList<>();
        }
    }

    @Override
    public void updateSessionTitle(String sessionId, String title) {
        chatSessionRepository.findById(sessionId)
                .ifPresent(entity -> {
                    entity.setTitle(title);
                    entity.setLastMessageAt(LocalDateTime.now());
                    chatSessionRepository.save(entity);
                    log.debug("세션 제목 업데이트: {} ({}자)", sessionId, title != null ? title.length() : 0);  // 제목은 첫 질문 앞부분이라 본문을 남기지 않는다
                });
    }

    @Override
    public void updateLastMessageTime(String sessionId) {
        chatSessionRepository.findById(sessionId)
                .ifPresent(entity -> {
                    entity.setLastMessageAt(LocalDateTime.now());
                    chatSessionRepository.save(entity);
                    log.debug("세션 마지막 메시지 시간 업데이트: {}", sessionId);
                });
    }

    @Override
    public String generateSessionTitle(String firstMessage) {
        String title = firstMessage == null ? "" : firstMessage.trim();
        if (title.isEmpty()) {
            return "새 채팅";
        }

        // 말줄임표를 포함해 최대 30 코드 포인트. 보조 문자의 서로게이트 쌍을 나누지 않는다.
        if (title.length() <= 30 || title.codePointCount(0, title.length()) <= 30) {
            return title;
        }
        return title.substring(0, title.offsetByCodePoints(0, 27)) + "...";
    }

    @Override
    public void deleteSession(String sessionId) {
        log.info("세션 삭제 시작: {}", sessionId);

        // 1. 채팅 이력 삭제 (JdbcChatMemoryRepository → spring_ai_chat_memory 테이블)
        chatMemory.clear(sessionId);
        log.info("세션 {} 채팅 이력 삭제 완료", sessionId);

        // 2. 세션 정보 삭제
        chatSessionRepository.deleteById(sessionId);
        log.info("세션 삭제 완료: {}", sessionId);
    }
}
