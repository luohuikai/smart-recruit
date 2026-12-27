package com.recruit.agent.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 面试官的话是边生成边显示的：模型吐出来的是半截 JSON，要从里面取出 message 已经出来的那几个字。
 */
class PartialJsonTest {

    @Test
    void returnsWhatHasArrivedOfTheMessageSoFar() {
        assertEquals("", PartialJson.partialString("{\"action\": \"probe\", \"mes", "message"));
        assertEquals("", PartialJson.partialString("{\"action\": \"probe\", \"message\":", "message"));
        assertEquals("", PartialJson.partialString("{\"action\": \"probe\", \"message\": ", "message"));
        assertEquals("你", PartialJson.partialString("{\"action\": \"probe\", \"message\": \"你", "message"));
        assertEquals("你提到用了缓存，具体", PartialJson.partialString(
                "{\"action\": \"probe\", \"message\": \"你提到用了缓存，具体", "message"));
        // 写完了就停在结束的引号上，后面的 } 和别的字段不会带出来
        assertEquals("你提到用了缓存。", PartialJson.partialString(
                "{\"action\": \"probe\", \"message\": \"你提到用了缓存。\", \"next\": 3}", "message"));
    }

    @Test
    void theMessageMayComeBeforeTheAction() {
        assertEquals("好的，下一题。", PartialJson.partialString(
                "{\"message\": \"好的，下一题。\", \"action\": \"move_on\"}", "message"));
    }

    @Test
    void escapesAreDecodedAsSoonAsTheyAreComplete() {
        assertEquals("第一行\n第二行", PartialJson.partialString(
                "{\"message\": \"第一行\\n第二行\\", "message"));
        assertEquals("他说\"好\"", PartialJson.partialString("{\"message\": \"他说\\\"好\\\"\"", "message"));
        assertEquals("表情😀", PartialJson.partialString("{\"message\": \"表情\\ud83d\\ude00", "message"));
    }

    @Test
    void halfWrittenEscapesWaitForTheNextPiece() {
        // 结尾是一个孤立的反斜杠
        assertEquals("路径 C:", PartialJson.partialString("{\"message\": \"路径 C:\\", "message"));
        // unicode 码点转义只到了三位
        assertEquals("表情 ", PartialJson.partialString("{\"message\": \"表情 \\ud83", "message"));
    }

    @Test
    void nothingIsReadWhenTheKeyIsMissingOrTheValueIsNotAString() {
        assertEquals("", PartialJson.partialString("", "message"));
        assertEquals("", PartialJson.partialString(null, "message"));
        assertEquals("", PartialJson.partialString("{\"action\": \"probe\"}", "message"));
        assertEquals("", PartialJson.partialString("{\"action\": 1, \"message\": 12}", "message"));
        assertEquals("", PartialJson.partialString("{\"action\": 1, \"message\": {\"a\": 1}}", "message"));
        // 文本里出现过这个词，但不是键
        assertEquals("", PartialJson.partialString("{\"note\": \"please output message: ok\"}", "message"));
    }

    @Test
    void theKeyIsMatchedLiterally() {
        // 键名里的点就是点，不当通配符用
        assertEquals("1", PartialJson.partialString("{\"aXb\": \"0\", \"a.b\": \"1\"}", "a.b"));
    }
}
