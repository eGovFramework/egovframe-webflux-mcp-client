package com.example.client.controller;

import com.example.client.service.EgovOllamaModelService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/ollama")
@RequiredArgsConstructor
public class EgovOllamaModelController {

    private final EgovOllamaModelService ollamaModelService;

    @Value("${spring.ai.ollama.chat.options.model}")
    private String defaultModel;

    @Value("${spring.ai.model.chat:ollama}")
    private String activeChatBackend;

    /** Ollama 응답을 기다리는 블로킹 호출이라 이벤트 루프 밖(boundedElastic)에서 실행한다. */
    @GetMapping("/models")
    public Mono<ResponseEntity<Map<String, Object>>> getInstalledModels() {
        return Mono.fromCallable(this::findInstalledModels).subscribeOn(Schedulers.boundedElastic());
    }

    private ResponseEntity<Map<String, Object>> findInstalledModels() {
        log.info("Ollama 모델 목록 요청 수신");

        Map<String, Object> response = new HashMap<>();

        // 실제 LLM 백엔드(ollama/openai 등)를 프론트엔드에 전달. 비-Ollama 백엔드일 때 모델 셀렉트를 잠그는 데 사용
        response.put("activeChatBackend", activeChatBackend);

        try {
            boolean isAvailable = ollamaModelService.isOllamaAvailable();
            response.put("available", isAvailable);

            if (isAvailable) {
                List<String> models = ollamaModelService.getInstalledModels();
                response.put("models", models);
                response.put("count", models.size());
                response.put("defaultModel", defaultModel);
                response.put("success", true);

                log.info("Ollama 모델 목록 조회 성공: {}개 모델 발견, 기본 모델: {}", models.size(), defaultModel);
            } else {
                response.put("models", List.of());
                response.put("count", 0);
                response.put("defaultModel", defaultModel);
                response.put("success", false);
                response.put("message", "Ollama 서버가 응답하지 않습니다. Ollama 실행 여부와 spring.ai.ollama.base-url 을 확인하세요.");

                log.warn("Ollama가 사용할 수 없습니다.");
            }

        } catch (Exception e) {
            log.error("Ollama 모델 목록 조회 중 오류 발생", e);

            response.put("available", false);
            response.put("models", List.of());
            response.put("count", 0);
            response.put("success", false);
            response.put("message", "모델 목록 조회 중 오류가 발생했습니다: " + e.getMessage());
        }

        return ResponseEntity.ok(response);
    }
}
