package com.example.client.config;

import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.mcp.client.common.autoconfigure.properties.McpStdioClientProperties;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.transport.ServerParameters;
import io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import reactor.core.publisher.Flux;

import static org.assertj.core.api.Assertions.assertThat;

class EgovMcpStdioDisconnectTest {

    @Test
    void disconnectReleasesExclusiveFileBeforeReconnect(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("workspace.lock");
        Path pid = dir.resolve("server.pid");
        var props = new McpStdioClientProperties();
        props.getConnections().put("local", new McpStdioClientProperties.Parameters(
                ProcessHandle.current().info().command().orElseThrow(),
                List.of("-cp", System.getProperty("java.class.path"), Server.class.getName()),
                Map.of("EGOV_STDIO_TEST_LOCK", file.toString())));
        var registry = new EgovMcpServerRegistry(null, props, null, new ObjectMapper(), null, 15_000, "test", "");
        try (var channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            var connection = registry.connect("local");
            assertThat(connection.status()).as("연결 실패 사유: %s", connection.lastError()).isEqualTo("CONNECTED");
            assertThat(channel.tryLock()).isNull();
            var first = ProcessHandle.of(Long.parseLong(Files.readString(pid))).orElseThrow();
            registry.disconnect("local");
            assertThat(first.isAlive()).as("해제 응답 시 이전 서버").isFalse();

            // Windows에서 강제 종료 후 파일 잠금 정리는 비동기입니다. 새 서버가 첫 시도에 잠금을 얻어야 합니다.
            connection = registry.connect("local");
            assertThat(connection.status()).as("연결 실패 사유: %s", connection.lastError()).isEqualTo("CONNECTED");
            assertThat(channel.tryLock()).isNull();
        } finally {
            registry.disconnect("local");
        }
    }

    @Test
    void keepsUtf8DiagnosticsSeparateFromConcurrentResponses(@TempDir Path dir) throws Exception {
        Path file = Files.createFile(dir.resolve("프로젝트 잠금"));
        String label = "한글 서버";
        // Windows java.exe의 명령행 코드 페이지와 무관하게 한글 경로를 전달합니다.
        var params = ServerParameters.builder(ProcessHandle.current().info().command().orElseThrow())
                .args("-cp", System.getProperty("java.class.path"), Server.class.getName())
                .env(Map.of("EGOV_STDIO_TEST_LOCK", file.toString(), "EGOV_STDIO_TEST_LABEL", label)).build();
        var diagnostic = new CompletableFuture<String>();
        var transport = new EgovWindowsStdioClientTransport(params, new JacksonMcpJsonMapper(new ObjectMapper()),
                line -> {
                    if (line.startsWith("ready:")) diagnostic.complete(line);
                    else System.err.println(line);
                });
        var client = McpClient.async(transport).build();
        try {
            var result = client.initialize().block(Duration.ofSeconds(15));
            assertThat(result.serverInfo().name()).isEqualTo(label.repeat(1024));
            assertThat(diagnostic.get(5, TimeUnit.SECONDS)).isEqualTo("ready:" + label);
            var replies = Flux.range(0, 8).flatMap(i -> client.listTools(), 4)
                    .collectList().block(Duration.ofSeconds(10));
            assertThat(replies).hasSize(8).allSatisfy(reply -> assertThat(reply.tools()).isEmpty());
        } finally {
            client.closeGracefully().block(Duration.ofSeconds(5));
        }
        var pid = Long.parseLong(Files.readString(dir.resolve("server.pid")));
        assertThat(ProcessHandle.of(pid).filter(ProcessHandle::isAlive)).isEmpty();
    }

    public static class Server {
        public static void main(String[] args) throws Exception {
            Path file = Path.of(System.getenv("EGOV_STDIO_TEST_LOCK"));
            try (var channel = FileChannel.open(file, StandardOpenOption.WRITE);
                    var lock = channel.tryLock()) {
                if (lock == null) throw new IllegalStateException("작업 파일을 이미 사용 중입니다.");
                Files.writeString(file.resolveSibling("server.pid"), Long.toString(ProcessHandle.current().pid()));
                var transport = new StdioServerTransportProvider(new JacksonMcpJsonMapper(new ObjectMapper()));
                String label = System.getenv("EGOV_STDIO_TEST_LABEL");
                if (label != null) {
                    System.err.write(("ready:" + label + "\r\n").getBytes(StandardCharsets.UTF_8));
                    System.err.flush();
                }
                var server = McpServer.sync(transport).serverInfo(label == null ? "local" : label.repeat(1024), "1")
                        .capabilities(McpSchema.ServerCapabilities.builder().tools(false).build()).build();
                try {
                    new CountDownLatch(1).await(30, TimeUnit.SECONDS);
                } finally {
                    server.close();
                }
            }
        }
    }
}
