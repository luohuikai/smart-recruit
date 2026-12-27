package com.recruit.agent.client;

import com.recruit.agent.config.SecretsFile;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 向量化服务的连通性检查（手动运行，类名不带 Test，mvn test 不会自动执行）：
 *
 * <pre>
 *   EMBEDDING_API_KEY=... mvn test -pl agent-service -am -Dtest=EmbeddingLiveCheck \
 *       -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 *
 * <p>大模型配置和 agent-service 一样读 backend/secrets.env（没有文件时读环境变量）；没有 EMBEDDING_API_KEY 时跳过。会真实调用一次向量化接口（3 条短文本）。
 */
class EmbeddingLiveCheck {

    @Test
    void embedsRealTexts() {
        String apiKey = SecretsFile.resolve("EMBEDDING_API_KEY");
        Assumptions.assumeTrue(apiKey != null && !apiKey.isBlank(), "没有配置 EMBEDDING_API_KEY，跳过");
        EmbeddingClient client = new EmbeddingClient(
                SecretsFile.resolve("EMBEDDING_BASE_URL", "https://open.bigmodel.cn/api/paas/v4"),
                apiKey,
                SecretsFile.resolve("EMBEDDING_MODEL", "embedding-3"),
                0, 10);

        List<float[]> vectors = client.embed(List.of(
                "岗位名称：Java后端开发工程师\n技能要求：Java,Spring Boot,MySQL,Redis",
                "岗位名称：Golang后端开发工程师\n技能要求：Go,微服务,MySQL,Kubernetes",
                "岗位名称：UI/UX设计师\n技能要求：Figma,交互设计,视觉设计"));

        double backendToBackend = cosine(vectors.get(0), vectors.get(1));
        double backendToDesign = cosine(vectors.get(0), vectors.get(2));
        System.out.printf("向量化连通性: model=%s dim=%d count=%d cos(Java后端, Go后端)=%.4f cos(Java后端, UI设计)=%.4f%n",
                client.model(), vectors.get(0).length, vectors.size(), backendToBackend, backendToDesign);

        assertEquals(3, vectors.size());
        assertTrue(backendToBackend > backendToDesign, "同类岗位的相似度应高于跨类岗位");
    }

    private static double cosine(float[] a, float[] b) {
        double dot = 0;
        double normA = 0;
        double normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += (double) a[i] * b[i];
            normA += (double) a[i] * a[i];
            normB += (double) b[i] * b[i];
        }
        return dot / Math.sqrt(normA * normB);
    }
}
