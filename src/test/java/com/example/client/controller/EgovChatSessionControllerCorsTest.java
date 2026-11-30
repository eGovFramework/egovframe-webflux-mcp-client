package com.example.client.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.example.client.service.EgovChatSessionService;

/**
 * 세션 API 가 다른 출처(Origin)의 브라우저 요청에 CORS 허용을 내주지 않는지 확인한다.
 *
 * 컨트롤러에 @CrossOrigin(origins = "*") 가 있으면, 이 앱을 띄워 둔 사용자가 연 아무 외부
 * 웹사이트의 스크립트가 세션 목록과 대화 이력을 읽어 갈 수 있는 문제가 생긴다. 채팅 화면은 같은 출처에서
 * 제공되므로 CORS 허용이 필요 없다.
 */
class EgovChatSessionControllerCorsTest {

    private static final String EVIL_ORIGIN = "https://evil.example";

    @Test
    @DisplayName("다른 출처의 세션 목록 조회에는 CORS 허용 헤더가 붙지 않는다")
    void crossOriginReadIsNotAllowed() {
        EgovChatSessionService service = mock(EgovChatSessionService.class);
        when(service.getAllSessions()).thenReturn(List.of());

        client(service).get().uri("http://localhost:8080/api/chat/sessions")
                .header(HttpHeaders.ORIGIN, EVIL_ORIGIN)
                .exchange()
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
    }

    @Test
    @DisplayName("다른 출처의 사전 요청(preflight)은 거부된다")
    void crossOriginPreflightIsRejected() {
        client(mock(EgovChatSessionService.class)).options().uri("http://localhost:8080/api/chat/sessions/abc")
                .header(HttpHeaders.ORIGIN, EVIL_ORIGIN)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, HttpMethod.DELETE.name())
                .exchange()
                .expectStatus().isForbidden()
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
    }

    private WebTestClient client(EgovChatSessionService service) {
        return WebTestClient.bindToController(new EgovChatSessionController(service)).build();
    }
}
