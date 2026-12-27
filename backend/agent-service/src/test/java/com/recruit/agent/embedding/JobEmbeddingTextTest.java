package com.recruit.agent.embedding;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JobEmbeddingTextTest {

    @Test
    void joinsFieldsInFixedOrder() {
        String text = JobEmbeddingText.of(" Java后端开发工程师 ", "Java,Spring Boot,MySQL",
                "负责订单服务的开发与维护。", "本科及以上学历，3 年以上经验。");

        assertEquals("岗位名称：Java后端开发工程师\n技能要求：Java,Spring Boot,MySQL\n"
                + "岗位职责：负责订单服务的开发与维护。\n任职要求：本科及以上学历，3 年以上经验。", text);
    }

    @Test
    void skipsBlankFields() {
        assertEquals("岗位名称：测试工程师", JobEmbeddingText.of("测试工程师", null, "  ", ""));
        assertEquals("", JobEmbeddingText.of(null, null, null, null));
    }

    @Test
    void capsEachFieldSeparatelySoEveryFieldIsRepresented() {
        String longSkills = "技".repeat(300);
        String longDescription = "责".repeat(1000);
        String longRequirements = "求".repeat(1000);

        String text = JobEmbeddingText.of("算法工程师", longSkills, longDescription, longRequirements);

        assertEquals("岗位名称：算法工程师\n"
                + "技能要求：" + "技".repeat(200) + "\n"
                + "岗位职责：" + "责".repeat(400) + "\n"
                + "任职要求：" + "求".repeat(400), text);
    }
}
