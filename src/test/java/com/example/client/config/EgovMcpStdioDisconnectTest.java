package com.example.client.config;

import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.mcp.client.common.autoconfigure.properties.McpStdioClientProperties;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;

import static org.assertj.core.api.Assertions.assertThat;

class EgovMcpStdioDisconnectTest {

    @Test
    void disconnectReleasesExclusiveFileBeforeReconnect(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("workspace.lock");
        var props = new McpStdioClientProperties();
        props.getConnections().put("local", new McpStdioClientProperties.Parameters(
                ProcessHandle.current().info().command().orElseThrow(),
                List.of("-cp", System.getProperty("java.class.path"), Server.class.getName(), file.toString()),
                Map.of()));
        var registry = new EgovMcpServerRegistry(null, props, null, new ObjectMapper(), null, 15_000, "test", "");
        try (var channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            var connection = registry.connect("local");
            assertThat(connection.status()).as("연결 실패 사유: %s", connection.lastError()).isEqualTo("CONNECTED");
            assertThat(channel.tryLock()).isNull();
            registry.disconnect("local");
            try (var lock = channel.tryLock()) {
                assertThat(lock).isNotNull();
            }
            connection = registry.connect("local");
            assertThat(connection.status()).as("연결 실패 사유: %s", connection.lastError()).isEqualTo("CONNECTED");
            assertThat(channel.tryLock()).isNull();
        } finally {
            registry.disconnect("local");
        }
    }

    public static class Server {
        public static void main(String[] args) throws Exception {
            try (var channel = FileChannel.open(Path.of(args[0]), StandardOpenOption.WRITE);
                    var lock = channel.tryLock()) {
                if (lock == null) throw new IllegalStateException("작업 파일을 이미 사용 중입니다.");
                var transport = new StdioServerTransportProvider(new JacksonMcpJsonMapper(new ObjectMapper()));
                var server = McpServer.sync(transport).serverInfo("local", "1")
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
