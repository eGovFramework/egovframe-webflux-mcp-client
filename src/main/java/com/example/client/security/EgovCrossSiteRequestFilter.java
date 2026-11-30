package com.example.client.security;

import java.net.URI;
import java.util.Set;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.PathContainer;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

/**
 * 다른 출처(웹사이트)에서 브라우저를 통해 들어오는 /api 요청을 거부하는 필터.
 *
 * 이 앱의 REST API 에는 인증이 없고, 기본적으로 127.0.0.1 에만 열려 있다. 그래도 이 앱을 띄워 둔
 * 사용자가 브라우저로 다른 사이트를 열면, 그 사이트의 스크립트가 사용자의 브라우저를 통해
 * localhost:8080 으로 요청을 보낼 수 있다. CORS 허용이 없으면 응답은 읽지 못하지만, 본문 없는 POST 나
 * multipart POST 는 사전 확인 없이 그대로 처리된다. 예를 들어 [위험 작업 허용] 을 켜거나
 * (POST /api/mcp/servers/{name}/restricted/true) 임의 문서를 서버 지식 베이스에 적재할 수 있다
 * (POST /api/documents/ingest, MCP 키는 이 앱이 붙여 준다).
 *
 * 판정 기준
 *   - Sec-Fetch-Site 가 있으면 same-origin 과 none(주소창 입력 등) 만 허용한다. 최신 브라우저는 모든
 *     요청에 이 헤더를 붙이며, 다른 사이트에서 온 요청은 cross-site 가 된다.
 *   - Origin 이 있으면 이 요청의 주소(scheme://host:port)와 같아야 한다. Sec-Fetch-Site 를 보내지
 *     않는 브라우저에 대비한 검사다.
 *   - 두 헤더가 모두 없는 요청(curl 등 직접 호출)은 브라우저를 거치지 않은 것이므로 통과시킨다.
 *
 * 화면 경로(/, /ingest)는 검사하지 않는다. 다른 사이트의 링크를 눌러 이 앱 화면으로 들어오는 것은
 * 정상적인 이동이고, 화면이 부르는 /api 요청은 같은 출처라 통과한다.
 *
 * /api 여부는 Spring 라우터와 같은 PathPattern 매칭으로 판정한다. 원문 문자열로 비교하면
 * /%61pi/... 처럼 표현만 바꾼 요청이 검사를 건너뛰고 컨트롤러에 닿는다.
 */
@Slf4j
@Component
@Order(-100)
public class EgovCrossSiteRequestFilter implements WebFilter {

    private static final PathPattern API_PATTERN = PathPatternParser.defaultInstance.parse("/api/**");

    /** 브라우저가 같은 출처이거나 사용자가 직접 연 요청임을 뜻하는 Sec-Fetch-Site 값. */
    private static final Set<String> ALLOWED_FETCH_SITES = Set.of("same-origin", "none");

    private static final String SEC_FETCH_SITE = "Sec-Fetch-Site";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        PathContainer path = request.getPath().pathWithinApplication();
        if (!API_PATTERN.matches(path)) {
            return chain.filter(exchange);
        }

        String fetchSite = request.getHeaders().getFirst(SEC_FETCH_SITE);
        if (fetchSite != null && !ALLOWED_FETCH_SITES.contains(fetchSite.toLowerCase())) {
            return reject(exchange, "Sec-Fetch-Site=" + fetchSite);
        }

        String origin = request.getHeaders().getFirst(HttpHeaders.ORIGIN);
        if (origin != null && !origin.equalsIgnoreCase(ownOrigin(request.getURI()))) {
            return reject(exchange, "Origin=" + origin);
        }

        return chain.filter(exchange);
    }

    /** 요청 주소의 출처. 기본 포트는 브라우저가 Origin 에서 생략하므로 같은 방식으로 생략한다. */
    static String ownOrigin(URI uri) {
        String scheme = uri.getScheme() != null ? uri.getScheme() : "http";
        int port = uri.getPort();
        boolean defaultPort = port == -1
                || ("http".equalsIgnoreCase(scheme) && port == 80)
                || ("https".equalsIgnoreCase(scheme) && port == 443);
        return scheme + "://" + uri.getHost() + (defaultPort ? "" : ":" + port);
    }

    private Mono<Void> reject(ServerWebExchange exchange, String reason) {
        log.warn("[보안] 다른 출처의 API 요청 차단 - {} {}, {}",
                exchange.getRequest().getMethod(), exchange.getRequest().getPath().value(), reason);
        exchange.getResponse().setStatusCode(HttpStatus.FORBIDDEN);
        return exchange.getResponse().setComplete();
    }
}
