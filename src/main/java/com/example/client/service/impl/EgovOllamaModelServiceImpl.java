package com.example.client.service.impl;

import com.example.client.service.EgovOllamaModelService;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;

import org.egovframe.rte.fdl.cmmn.EgovAbstractServiceImpl;
import org.springframework.ai.model.ollama.autoconfigure.OllamaConnectionDetails;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Ollama 상태와 모델 목록을 Ollama REST API 로 조회한다.
 *
 * 채팅과 같은 주소(spring.ai.ollama.base-url)를 보므로, 화면의 상태 표시와 실제 채팅 가능 여부가 어긋나지 않는다.
 * `ollama --version` 은 Ollama 가 꺼져 있어도 정상 종료(0)하므로 판정에 쓸 수 없다.
 *
 * OllamaApi 빈을 쓰지 않는 이유는 응답 대기 시간이 추론용으로 5분이라 상태 확인에는 너무 길기 때문이다.
 */
@Slf4j
@Service
public class EgovOllamaModelServiceImpl extends EgovAbstractServiceImpl implements EgovOllamaModelService {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(10);

    private final String baseUrl;
    private final RestClient restClient;

    public EgovOllamaModelServiceImpl(OllamaConnectionDetails connectionDetails) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(CONNECT_TIMEOUT);
        requestFactory.setReadTimeout(READ_TIMEOUT);

        this.baseUrl = connectionDetails.getBaseUrl();
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public boolean isOllamaAvailable() {
        try {
            restClient.get().uri("/api/version").retrieve().toBodilessEntity();
            return true;
        } catch (RestClientException e) {
            log.debug("Ollama 응답 없음 - {}: {}", baseUrl, e.getMessage());
            return false;
        }
    }

    @Override
    public List<String> getInstalledModels() {
        JsonNode response = restClient.get().uri("/api/tags").retrieve().body(JsonNode.class);

        List<String> models = new ArrayList<>();
        if (response != null) {
            for (JsonNode model : response.path("models")) {
                String name = model.path("name").asText();
                if (!name.isBlank()) {
                    models.add(name);
                }
            }
        }
        log.debug("발견된 Ollama 모델: {}", models);
        return models;
    }
}
