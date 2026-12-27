package com.recruit.agent.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 文本向量化客户端（OpenAI 兼容的 /embeddings 接口）。
 *
 * <p>智谱、阿里云百炼、硅基流动等服务都兼容这个协议，通过 embedding.base-url / model 切换。
 * 调用方拿到的向量顺序与输入文本一致。
 */
@Component
public class EmbeddingClient {

    private final RestClient restClient;
    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final int dimensions;
    private final int batchSize;

    public EmbeddingClient(@Value("${embedding.base-url:}") String baseUrl,
                           @Value("${embedding.api-key:}") String apiKey,
                           @Value("${embedding.model:}") String model,
                           @Value("${embedding.dimensions:0}") int dimensions,
                           @Value("${embedding.batch-size:10}") int batchSize) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(60));
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.model = model;
        this.dimensions = dimensions;
        this.batchSize = Math.max(1, batchSize);
    }

    /** 是否已配置向量化服务；未配置时依赖向量的功能不可用，其余功能不受影响 */
    public boolean enabled() {
        return StringUtils.hasText(apiKey) && StringUtils.hasText(baseUrl) && StringUtils.hasText(model);
    }

    /** 配置的 Key。只用来把服务商报错里带出来的 Key 擦掉（见 KeyRedactor），不要写进日志或返回给前端 */
    public String apiKey() {
        return apiKey;
    }

    public String model() {
        return model;
    }

    /** 服务商的主机名，例如 open.bigmodel.cn；页面上显示“连的是哪一家”用 */
    public String provider() {
        return StringUtils.hasText(baseUrl) ? URI.create(baseUrl).getHost() : null;
    }

    /** 向量维度；返回 null 表示由模型决定 */
    public Integer dimensions() {
        return dimensions > 0 ? dimensions : null;
    }

    /**
     * 把一批文本向量化，按 batch-size 分批请求。
     * 某一批失败时整体抛出异常，已经成功的批次由调用方自己缓存。
     */
    public List<float[]> embed(List<String> texts) {
        if (!enabled()) {
            throw new IllegalStateException("向量化服务未配置（embedding.api-key / base-url / model）");
        }
        List<float[]> vectors = new ArrayList<>(texts.size());
        for (int from = 0; from < texts.size(); from += batchSize) {
            vectors.addAll(embedBatch(texts.subList(from, Math.min(texts.size(), from + batchSize))));
        }
        return vectors;
    }

    private List<float[]> embedBatch(List<String> texts) {
        try {
            return request(texts);
        } catch (HttpStatusCodeException e) {
            int status = e.getStatusCode().value();
            // 请求因内容被拒（不是鉴权或限流问题）时，多半是这一批太长：各家对单次条数和 token 上限的规定不同，
            // 对半拆开后重试，单条仍然被拒就原样抛出
            if (texts.size() > 1 && (status == 400 || status == 413 || status == 422)) {
                int mid = texts.size() / 2;
                List<float[]> vectors = new ArrayList<>(embedBatch(texts.subList(0, mid)));
                vectors.addAll(embedBatch(texts.subList(mid, texts.size())));
                return vectors;
            }
            // 不把响应体带进异常信息：部分服务会在错误响应里回显请求内容
            throw new IllegalStateException("向量化服务调用失败：HTTP " + status, e);
        }
    }

    @SuppressWarnings("unchecked")
    private List<float[]> request(List<String> texts) {
        Map<String, Object> body = new HashMap<>();
        body.put("model", model);
        body.put("input", texts);
        if (dimensions > 0) {
            body.put("dimensions", dimensions);
        }
        Map<String, Object> response = restClient.post()
                .uri("/embeddings")
                .header("Authorization", "Bearer " + apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(Map.class);
        if (response == null) {
            throw new IllegalStateException("向量化服务返回为空");
        }
        List<Map<String, Object>> data = (List<Map<String, Object>>) response.get("data");
        if (data == null || data.size() != texts.size()) {
            throw new IllegalStateException("向量化服务返回的向量数量与输入不一致");
        }
        // 返回顺序由每项的 index 决定，不保证与请求顺序相同
        data.sort(Comparator.comparingInt(item -> ((Number) item.getOrDefault("index", 0)).intValue()));
        List<float[]> vectors = new ArrayList<>(data.size());
        for (Map<String, Object> item : data) {
            List<Number> values = (List<Number>) item.get("embedding");
            if (values == null || values.isEmpty()) {
                throw new IllegalStateException("向量化服务返回了空向量");
            }
            float[] vector = new float[values.size()];
            for (int i = 0; i < vector.length; i++) {
                vector[i] = values.get(i).floatValue();
            }
            vectors.add(vector);
        }
        return vectors;
    }
}
