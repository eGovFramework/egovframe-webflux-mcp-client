package com.example.client.controller;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.example.client.service.EgovChatSessionService;

class EgovChatSessionTitleTest {
    private final EgovChatSessionService service = mock(EgovChatSessionService.class);
    private final WebTestClient client = WebTestClient.bindToController(new EgovChatSessionController(service)).build();

    private WebTestClient.ResponseSpec update(Object body) {
        return client.put().uri("/api/chat/sessions/abc/title")
                .contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"title\":null}", "{\"title\":\"\"}", "{\"title\":\"   \"}"})
    void rejectsMissingOrBlankTitle(String json) {
        update(json).expectStatus().isBadRequest();
        verifyNoInteractions(service);
    }

    @Test
    void rejectsTitleOverColumnLimit() {
        update(Map.of("title", "가".repeat(501))).expectStatus().isBadRequest();
        verifyNoInteractions(service);
    }

    @Test
    void acceptsFiveHundredCharactersIncludingSupplementaryCharacters() {
        String title = "가".repeat(499) + "\uD840\uDC00";
        when(service.sessionExists("abc")).thenReturn(true);
        update(Map.of("title", title)).expectStatus().isOk();
        verify(service).updateSessionTitle("abc", title);
    }

    @Test
    void missingSessionIsNotUpdated() {
        update(Map.of("title", "제목")).expectStatus().isNotFound();
        verify(service).sessionExists("abc");
        verifyNoMoreInteractions(service);
    }

    @Test
    void persistenceFailureIsNotAValidationError() {
        when(service.sessionExists("abc")).thenReturn(true);
        doThrow(new IllegalStateException("storage unavailable")).when(service).updateSessionTitle("abc", "제목");
        update(Map.of("title", "제목")).expectStatus().is5xxServerError();
    }
}
