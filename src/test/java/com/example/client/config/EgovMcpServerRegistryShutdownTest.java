package com.example.client.config;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.ai.mcp.client.common.autoconfigure.properties.McpStreamableHttpClientProperties;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.web.reactive.function.client.WebClient;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.netty.handler.codec.http.HttpMethod;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.netty.http.server.HttpServer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class EgovMcpServerRegistryShutdownTest {

    @Test
    void contextWaitsForSessionDeleteResponse() throws Exception {
        var mapper = new ObjectMapper();
        var deleted = new CompletableFuture<String>();
        var reply = Sinks.<Void>empty();
        var server = HttpServer.create().host("127.0.0.1").port(0).handle((request, response) -> {
            if (request.method().equals(HttpMethod.DELETE)) {
                deleted.complete(request.requestHeaders().get("Mcp-Session-Id"));
                return reply.asMono().then(response.status(200).send());
            }
            if (request.method().equals(HttpMethod.GET)) return response.status(405).send();
            var jsonBody = request.receive().aggregate().asString()
                    .flatMap(body -> Mono.fromCallable(() -> mapper.readTree(body)));
            return jsonBody.flatMap(message -> {
                if (!message.has("id")) return response.status(202).send();
                String result;
                if (message.path("method").asText().equals("initialize")) {
                    response.header("Mcp-Session-Id", "session-one");
                    result = """
                            {"protocolVersion":%s,"capabilities":{"tools":{}},"serverInfo":{"name":"test","version":"1"}}
                            """.formatted(message.at("/params/protocolVersion"));
                } else {
                    result = "{\"tools\":[]}";
                }
                String json = """
                        {"jsonrpc":"2.0","id":%s,"result":%s}
                        """.formatted(message.get("id"), result);
                return response.header("Content-Type", "application/json").sendString(Mono.just(json)).then();
            });
        }).bindNow();

        try (var context = new GenericApplicationContext()) {
            var props = new McpStreamableHttpClientProperties();
            props.getConnections().put("test", new McpStreamableHttpClientProperties.ConnectionParameters(
                    "http://127.0.0.1:" + server.port(), "/mcp"));
            context.registerBean(EgovMcpServerRegistry.class, () -> new EgovMcpServerRegistry(
                    props, null, context.getBeanProvider(WebClient.Builder.class), mapper, null, 3000L, "test", "test"));
            context.refresh();
            var registry = context.getBean(EgovMcpServerRegistry.class);
            await().atMost(10, TimeUnit.SECONDS).until(registry::hasAnyConnected);
            var stopped = CompletableFuture.runAsync(context::close);
            try {
                assertThat(deleted.get(3, TimeUnit.SECONDS)).isEqualTo("session-one");
                assertThat(stopped).isNotDone();
            } finally {
                reply.tryEmitEmpty();
            }
            stopped.get(3, TimeUnit.SECONDS);
            assertThat(registry.hasAnyConnected()).isFalse();
        } finally {
            server.disposeNow();
        }
    }
}
