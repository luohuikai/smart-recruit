package com.recruit.agent.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class KeyRedactorTest {

    @Test
    void theConfiguredKeyIsReplacedWhereverItAppears() {
        assertEquals("Key 不对：***，请检查配置",
                KeyRedactor.redact("Key 不对：sk-1234567890abcdefghijklmnop，请检查配置", "sk-1234567890abcdefghijklmnop"));
        // 两个模型的 Key 各擦各的，没配置的（null 或空串）不影响
        assertEquals("对话 *** / 向量 ***",
                KeyRedactor.redact("对话 abcdef1234567890 / 向量 fedcba0987654321", "abcdef1234567890", null, "", "fedcba0987654321"));
    }

    @Test
    void stringsThatLookLikeKeysAreMaskedEvenWhenNotConfiguredHere() {
        assertEquals("认证失败：*** 和 ***",
                KeyRedactor.redact("认证失败：sk-a1b2c3d4e5f60718 和 a1b2c3d4e5f60718293a4b5c6d7e8f90.A1B2C3D4E5F6G7H8"));
    }

    @Test
    void ordinaryErrorTextIsLeftAlone() {
        String text = "大模型服务调用失败：HTTP 429，Rate limit reached (request id 20261227111111abcdef1234567890, open.bigmodel.cn)";
        assertEquals(text, KeyRedactor.redact(text, (String[]) null));
        assertNull(KeyRedactor.redact(null, "sk-1234567890abcdefghijklmnop"));
    }
}
