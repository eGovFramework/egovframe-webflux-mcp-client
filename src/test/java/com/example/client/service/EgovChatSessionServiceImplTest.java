package com.example.client.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.example.client.service.impl.EgovChatSessionServiceImpl;

class EgovChatSessionServiceImplTest {
    private final EgovChatSessionService service = new EgovChatSessionServiceImpl(null, null);

    @Test
    void keepsThirtyCodePointsAfterTrimming() {
        String title = "가".repeat(29) + "\uD840\uDC00";
        assertThat(service.generateSessionTitle("  " + title + "  ")).isEqualTo(title);
    }

    @Test
    void truncatesAfterTheEntireSupplementaryCharacter() {
        String prefix = "a".repeat(26) + "\uD840\uDC00";
        assertThat(service.generateSessionTitle(prefix + "bbbb")).isEqualTo(prefix + "...");
    }

    @Test
    void preservesShorteningAndFallbackForPlainText() {
        assertThat(service.generateSessionTitle("a".repeat(31))).isEqualTo("a".repeat(27) + "...");
        assertThat(service.generateSessionTitle(" \t ")).isEqualTo("새 채팅");
        assertThat(service.generateSessionTitle(null)).isEqualTo("새 채팅");
    }
}
