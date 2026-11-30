package com.example.client.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.web.reactive.function.server.RequestPredicates.GET;
import static org.springframework.web.reactive.function.server.RouterFunctions.route;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.server.ServerResponse;

import com.example.client.controller.EgovChatSessionController;
import com.example.client.dto.ChatSessionDto;
import com.example.client.service.EgovChatSessionService;

/**
 * 다른 출처(웹사이트)에서 브라우저를 통해 들어오는 /api 요청을 거부하는지 확인한다.
 *
 * CORS 허용을 없애도 본문 없는 POST 같은 요청은 사전 확인 없이 처리된다. 이 테스트는 그런 요청이
 * 컨트롤러까지 가지 않는지(서비스 호출 0회)를 본다. 요청은 절대 주소로 보낸다. 상대 경로로 보내면
 * 요청 호스트가 비어 이 앱 자신의 출처를 계산할 수 없다.
 */
class EgovCrossSiteRequestFilterTest {

    private static final String BASE = "http://localhost:8080";
    private static final String EVIL_ORIGIN = "https://evil.example";

    @Test
    @DisplayName("다른 출처의 POST 는 403 이고 컨트롤러에 닿지 않는다")
    void crossOriginPostIsRejected() {
        EgovChatSessionService service = mock(EgovChatSessionService.class);

        sessionClient(service).post().uri(BASE + "/api/chat/sessions")
                .header(HttpHeaders.ORIGIN, EVIL_ORIGIN)
                .exchange()
                .expectStatus().isForbidden();

        verify(service, never()).createNewSession();
    }

    @Test
    @DisplayName("Sec-Fetch-Site 가 cross-site 이면 Origin 이 없어도 403")
    void crossSiteFetchMetadataIsRejected() {
        EgovChatSessionService service = mock(EgovChatSessionService.class);

        sessionClient(service).get().uri(BASE + "/api/chat/sessions")
                .header("Sec-Fetch-Site", "cross-site")
                .exchange()
                .expectStatus().isForbidden();

        verify(service, never()).getAllSessions();
    }

    @Test
    @DisplayName("퍼센트 인코딩으로 /api 를 감춰도 403")
    void encodedApiPathIsRejected() {
        EgovChatSessionService service = mock(EgovChatSessionService.class);

        sessionClient(service).post().uri(URI.create(BASE + "/%61pi/chat/sessions"))
                .header(HttpHeaders.ORIGIN, EVIL_ORIGIN)
                .exchange()
                .expectStatus().isForbidden();

        verify(service, never()).createNewSession();
    }

    @Test
    @DisplayName("같은 출처의 요청(채팅 화면)은 통과한다")
    void sameOriginRequestPasses() {
        EgovChatSessionService service = mock(EgovChatSessionService.class);
        when(service.createNewSession()).thenReturn(new ChatSessionDto());

        sessionClient(service).post().uri(BASE + "/api/chat/sessions")
                .header(HttpHeaders.ORIGIN, BASE)
                .header("Sec-Fetch-Site", "same-origin")
                .exchange()
                .expectStatus().isOk();

        verify(service, times(1)).createNewSession();
    }

    @Test
    @DisplayName("Origin·Sec-Fetch-Site 가 없는 직접 호출(curl 등)은 통과한다")
    void requestWithoutBrowserHeadersPasses() {
        EgovChatSessionService service = mock(EgovChatSessionService.class);
        when(service.getAllSessions()).thenReturn(List.of());

        sessionClient(service).get().uri(BASE + "/api/chat/sessions")
                .exchange()
                .expectStatus().isOk();

        verify(service, times(1)).getAllSessions();
    }

    @Test
    @DisplayName("화면 경로는 다른 사이트의 링크로 들어와도 통과한다")
    void crossSiteNavigationToPageIsAllowed() {
        WebTestClient client = WebTestClient
                .bindToRouterFunction(route(GET("/"), request -> ServerResponse.ok().build()))
                .webFilter(new EgovCrossSiteRequestFilter())
                .build();

        client.get().uri(BASE + "/")
                .header("Sec-Fetch-Site", "cross-site")
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    @DisplayName("자기 출처 계산은 브라우저처럼 기본 포트를 생략한다")
    void ownOriginOmitsDefaultPort() {
        assertThat(EgovCrossSiteRequestFilter.ownOrigin(URI.create("http://localhost:8080/api/x")))
                .isEqualTo("http://localhost:8080");
        assertThat(EgovCrossSiteRequestFilter.ownOrigin(URI.create("http://127.0.0.1/api/x")))
                .isEqualTo("http://127.0.0.1");
        assertThat(EgovCrossSiteRequestFilter.ownOrigin(URI.create("https://example.go.kr:443/api/x")))
                .isEqualTo("https://example.go.kr");
    }

    private WebTestClient sessionClient(EgovChatSessionService service) {
        return WebTestClient.bindToController(new EgovChatSessionController(service))
                .webFilter(new EgovCrossSiteRequestFilter())
                .build();
    }
}
