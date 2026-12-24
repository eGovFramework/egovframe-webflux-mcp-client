package com.example.client.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClientException;

import com.example.client.service.impl.EgovOllamaModelServiceImpl;
import com.sun.net.httpserver.HttpServer;

/** Ollama 상태를 CLI 가 아니라 API 응답으로 판정하는지 확인한다. */
class EgovOllamaModelServiceImplTest {

    private HttpServer server;
    private EgovOllamaModelService service;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.start();
        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        service = new EgovOllamaModelServiceImpl(() -> baseUrl);
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    @DisplayName("Ollama 가 응답하면 사용 가능이고 모델 이름을 순서대로 돌려준다")
    void returnsModelsWhenOllamaResponds() {
        respond("/api/version", "{\"version\":\"0.40.12\"}");
        respond("/api/tags", "{\"models\":[{\"name\":\"qwen3:4b\",\"modified_at\":\"2026-12-01T10:00:00.123+09:00\","
                + "\"size\":1},{\"name\":\"llama3.2:latest\"}]}");

        assertThat(service.isOllamaAvailable()).isTrue();
        assertThat(service.getInstalledModels()).containsExactly("qwen3:4b", "llama3.2:latest");
    }

    @Test
    @DisplayName("받아 둔 모델이 없으면 사용 가능이지만 목록은 비어 있다")
    void returnsEmptyListWhenNoModelInstalled() {
        respond("/api/version", "{\"version\":\"0.40.12\"}");
        respond("/api/tags", "{\"models\":[]}");

        assertThat(service.isOllamaAvailable()).isTrue();
        assertThat(service.getInstalledModels()).isEmpty();
    }

    @Test
    @DisplayName("Ollama 가 꺼져 있으면 사용 불가이다")
    void unavailableWhenOllamaIsDown() {
        server.stop(0);

        assertThat(service.isOllamaAvailable()).isFalse();
    }

    @Test
    @DisplayName("모델 목록 조회 실패는 빈 목록이 아니라 예외로 알린다")
    void throwsWhenModelListFails() {
        server.stop(0);

        assertThatThrownBy(() -> service.getInstalledModels()).isInstanceOf(RestClientException.class);
    }

    private void respond(String path, String json) {
        server.createContext(path, exchange -> {
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
    }
}
