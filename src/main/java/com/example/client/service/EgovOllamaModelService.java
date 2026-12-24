package com.example.client.service;

import java.util.List;

/**
 * Ollama 모델 관리 서비스 인터페이스
 */
public interface EgovOllamaModelService {

    /** Ollama 서버가 응답하는지 확인한다. */
    boolean isOllamaAvailable();

    /** 설치된 모델 이름 목록. 조회에 실패하면 예외를 던진다. */
    List<String> getInstalledModels();
}
