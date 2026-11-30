package com.example.client.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.mcp.McpToolUtils;

import io.modelcontextprotocol.spec.McpSchema;

/**
 * [위험 작업 허용] 차단 검사가 걸릴 도구를 고르는 판정을 확인한다.
 *
 * 연결 때 받아 둔 원본 도구 이름과 LLM 에 노출된 콜백 이름을 그대로 비교하면
 * Spring AI 가 콜백 이름을 바꿔 노출하거나(delete-document → delete_document) 원본 목록이 비어 있는 경우
 * 원본 도구를 찾지 못하여 차단 검사 없이 통과시키게 된다.
 */
class EgovMcpServerRegistrySafetyGuardTest {

    @Test
    @DisplayName("Spring AI 가 바꿔 노출한 이름으로도 원본 도구를 찾는다")
    void findsToolByFormattedCallbackName() {
        McpSchema.Tool deleteTool = tool("delete-document", null);

        String callbackName = McpToolUtils.format("delete-document");

        assertThat(callbackName).isEqualTo("delete_document");
        assertThat(EgovMcpServerRegistry.findSourceTool(List.of(deleteTool), callbackName)).isSameAs(deleteTool);
    }

    @Test
    @DisplayName("이름이 바뀐 삭제 도구에도 차단 검사가 걸린다")
    void renamedDestructiveToolIsGuarded() {
        McpSchema.Tool deleteTool = tool("delete-document", null);

        McpSchema.Tool found = EgovMcpServerRegistry.findSourceTool(
                List.of(deleteTool), McpToolUtils.format("delete-document"));

        assertThat(EgovMcpServerRegistry.requiresGuard(found)).isTrue();
    }

    @Test
    @DisplayName("원본 정의를 찾지 못한 도구는 차단 쪽으로 판정한다")
    void unknownToolIsGuarded() {
        // 연결 때 도구 목록 조회가 실패해 원본 목록이 비어 있는 경우
        McpSchema.Tool found = EgovMcpServerRegistry.findSourceTool(List.of(), "drop_everything");

        assertThat(found).isNull();
        assertThat(EgovMcpServerRegistry.requiresGuard(found)).isTrue();
    }

    @Test
    @DisplayName("readOnlyHint 가 true 인 도구는 차단 검사 없이 통과한다")
    void readOnlyToolIsNotGuarded() {
        McpSchema.Tool search = tool("searchDocuments",
                new McpSchema.ToolAnnotations(null, true, false, null, false, null));

        McpSchema.Tool found = EgovMcpServerRegistry.findSourceTool(List.of(search), "searchDocuments");

        assertThat(EgovMcpServerRegistry.requiresGuard(found)).isFalse();
    }

    @Test
    @DisplayName("destructiveHint 가 true 인 도구는 이름과 관계없이 차단 검사가 걸린다")
    void destructiveHintIsGuarded() {
        McpSchema.Tool tool = tool("tidy-up",
                new McpSchema.ToolAnnotations(null, false, true, null, false, null));

        McpSchema.Tool found = EgovMcpServerRegistry.findSourceTool(List.of(tool), McpToolUtils.format("tidy-up"));

        assertThat(EgovMcpServerRegistry.requiresGuard(found)).isTrue();
    }

    private static McpSchema.Tool tool(String name, McpSchema.ToolAnnotations annotations) {
        return McpSchema.Tool.builder()
                .name(name)
                .inputSchema(new McpSchema.JsonSchema("object", null, null, null, null, null))
                .annotations(annotations)
                .build();
    }
}
