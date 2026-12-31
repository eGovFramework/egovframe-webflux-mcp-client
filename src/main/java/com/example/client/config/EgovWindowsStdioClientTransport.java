package com.example.client.config;

import org.springframework.beans.DirectFieldAccessor;

import io.modelcontextprotocol.client.transport.ServerParameters;
import io.modelcontextprotocol.client.transport.StdioClientTransport;
import io.modelcontextprotocol.json.McpJsonMapper;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/** Windows에서는 cmd.exe만 종료해도 npx와 서버가 표준 입력을 계속 기다립니다. */
final class EgovWindowsStdioClientTransport extends StdioClientTransport {

    EgovWindowsStdioClientTransport(ServerParameters params, McpJsonMapper mapper) {
        super(params, mapper);
    }

    @Override
    public Mono<Void> closeGracefully() {
        return Mono.defer(() -> {
            // SDK 0.18.3·2.1.1·2.2.1은 프로세스의 표준 입력을 닫는 공개 API가 없습니다.
            var process = (Process) new DirectFieldAccessor(this).getPropertyValue("process");
            if (process == null) return super.closeGracefully();

            // 실행기가 끝나면 부모 관계가 사라지므로 이 연결의 하위 프로세스만 미리 기록합니다.
            var children = process.descendants().map(child -> Mono.fromFuture(child.onExit())).toList();
            var eof = Mono.<Void>fromCallable(() -> {
                process.getOutputStream().close();
                return null;
            });
            // EOF 전달에 실패해도 SDK의 실행기 종료와 스케줄러 정리는 실행합니다.
            return Mono.whenDelayError(eof, super.closeGracefully(), Mono.when(children));
        }).subscribeOn(Schedulers.boundedElastic());
    }
}
