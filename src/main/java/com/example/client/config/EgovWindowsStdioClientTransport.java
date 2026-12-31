package com.example.client.config;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

import org.springframework.core.ResolvableType;
import org.springframework.core.codec.StringDecoder;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;

import io.modelcontextprotocol.client.transport.ServerParameters;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.json.TypeRef;
import io.modelcontextprotocol.spec.McpClientTransport;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCMessage;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;

/** Windows에서 cmd.exe 뒤의 npx와 서버에도 EOF를 전달하도록 연결별 파이프를 직접 관리합니다. */
@Slf4j
final class EgovWindowsStdioClientTransport implements McpClientTransport {

    private final McpJsonMapper mapper;
    private final Consumer<String> stderr;
    private final ServerParameters params;
    // 두 입력 파이프의 블로킹 읽기가 송신이나 다른 연결의 종료를 가로막지 않도록 분리합니다.
    private final Scheduler readers = Schedulers.newBoundedElastic(2, 1, "mcp-stdio-read");
    private final Scheduler writer = Schedulers.newBoundedElastic(1, 1024, "mcp-stdio-write");
    private final Mono<Process> started = Mono.fromCallable(this::start).subscribeOn(writer).cache();
    private final Mono<Void> shutdown = Mono.defer(this::stop).subscribeOn(Schedulers.boundedElastic())
            .doFinally(signal -> {
                readers.dispose();
                writer.dispose();
            }).cache();
    private Process process;
    private volatile boolean closing;

    EgovWindowsStdioClientTransport(ServerParameters params, McpJsonMapper mapper, Consumer<String> stderr) {
        this.params = params;
        this.mapper = mapper;
        this.stderr = stderr;
    }

    private synchronized Process start() throws IOException {
        if (closing) throw new IOException("이미 종료된 stdio 연결입니다.");
        var command = new ArrayList<String>(params.getArgs().size() + 1);
        command.add(params.getCommand());
        command.addAll(params.getArgs());
        var builder = new ProcessBuilder(command);
        builder.environment().putAll(params.getEnv());
        process = builder.start();
        return process;
    }

    @Override
    public Mono<Void> connect(Function<Mono<JSONRPCMessage>, Mono<JSONRPCMessage>> handler) {
        return started.doOnNext(child -> {
            lines(child.getErrorStream()).subscribe(stderr, this::readFailed);
            lines(child.getInputStream()).filter(line -> !line.isBlank())
                    .flatMap(line -> handler.apply(Mono.fromCallable(() -> McpSchema.deserializeJsonRpcMessage(mapper, line))))
                    .subscribe(null, this::readFailed);
        }).then();
    }

    private Flux<String> lines(InputStream stream) {
        var decoder = StringDecoder.textPlainOnly();
        decoder.setMaxInMemorySize(16 * 1024 * 1024);
        var buffers = DataBufferUtils.readInputStream(() -> stream, DefaultDataBufferFactory.sharedInstance, 8192);
        return decoder.decode(buffers, ResolvableType.forClass(String.class), null, Map.of()).subscribeOn(readers);
    }

    private void readFailed(Throwable error) {
        if (!closing) {
            log.warn("[MCP-stdio] 서버 출력 처리 실패", error);
            closeGracefully().subscribe(null, e -> log.warn("[MCP-stdio] 서버 종료 실패", e));
        }
    }

    @Override
    public Mono<Void> sendMessage(JSONRPCMessage message) {
        return started.publishOn(writer).flatMap(child -> Mono.fromCallable(() -> {
            if (closing) throw new IOException("이미 종료된 stdio 연결입니다.");
            var out = child.getOutputStream();
            out.write(mapper.writeValueAsBytes(message));
            out.write('\n');
            out.flush();
            return null;
        }));
    }

    @Override
    public <T> T unmarshalFrom(Object data, TypeRef<T> type) {
        return mapper.convertValue(data, type);
    }

    @Override
    public Mono<Void> closeGracefully() {
        return shutdown;
    }

    private synchronized Mono<Void> stop() {
        closing = true;
        if (process == null) return Mono.empty();
        // cmd가 끝나면 부모 관계가 사라지므로 먼저 이 연결의 하위 프로세스만 기록합니다.
        var children = process.descendants().map(child -> Mono.fromFuture(child.onExit())).toList();
        // 쓰기가 막혀 EOF 전달이 늦어져도 SDK와 같은 100ms 유예 후 직접 실행한 프로세스를 종료합니다.
        var exit = Mono.fromFuture(process.onExit()).timeout(Duration.ofMillis(100), Mono.defer(() -> {
            process.destroy();
            return Mono.fromFuture(process.onExit());
        }));
        var eof = Mono.<Void>fromCallable(() -> {
            process.getOutputStream().close();
            return null;
        });
        return Mono.whenDelayError(exit, eof, Mono.when(children));
    }
}
