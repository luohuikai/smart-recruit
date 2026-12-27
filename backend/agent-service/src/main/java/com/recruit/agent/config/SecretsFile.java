package com.recruit.agent.config;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 大模型密钥文件 backend/secrets.env 的读取。
 *
 * 真实 Key 不进 git：放在 backend/secrets.env（根目录 .gitignore 已忽略），仓库里只有 secrets.env.example 模板。
 * 规则是“文件里写了的以文件为准，没写的（或没有这个文件时）才用同名环境变量”：本机如果还留着同名环境变量，
 * 改文件就能生效，不会被环境变量盖回去；文件里留空表示明确不用（此时也不会退回环境变量）。
 *
 * 文件格式：每行 KEY=VALUE，值原样写在 = 后面（不要加引号），# 开头的行是注释。
 * 只认 {@link #PROPERTIES} 里列出的变量；数据库、Redis 密码和 JWT 密钥不放在这个文件里。
 */
public final class SecretsFile {

    /** 密钥文件名，放在 backend 目录下 */
    public static final String FILE_NAME = "secrets.env";
    /** 用它可以显式指定文件位置（测试或特殊部署时用）；指向的文件不存在就当作没有文件 */
    public static final String FILE_PROPERTY = "SECRETS_FILE";
    /**
     * 文件里认哪些变量，以及各自对应的配置项（和 application.yml 里的名字一致）：
     * 对话模型 llm.*，向量化模型 embedding.*
     */
    public static final Map<String, String> PROPERTIES = Map.of(
            "LLM_API_KEY", "llm.api-key",
            "LLM_BASE_URL", "llm.base-url",
            "LLM_MODEL", "llm.model",
            "LLM_EXTRA_BODY", "llm.extra-body",
            "EMBEDDING_API_KEY", "embedding.api-key",
            "EMBEDDING_BASE_URL", "embedding.base-url",
            "EMBEDDING_MODEL", "embedding.model");
    /** 文件里认哪些变量 */
    public static final List<String> KEYS = List.copyOf(PROPERTIES.keySet());
    /** 配置从哪来：读到文件是 file，没有文件、环境变量里有 Key 是 env，都没有是 none */
    public static final String SOURCE_FILE = "file";
    public static final String SOURCE_ENV = "env";
    public static final String SOURCE_NONE = "none";

    /** 相对工作目录依次找：backend/服务目录（dev-stack、IDEA 的模块目录）、backend、项目根 */
    static final List<String> SEARCH_PATHS = List.of(FILE_NAME, "../" + FILE_NAME, "../../" + FILE_NAME, "backend/" + FILE_NAME);

    private SecretsFile() {
    }

    /** 找到密钥文件并读出其中的变量；没有文件时返回空 */
    public static Optional<Map<String, String>> load(Path workingDir, String explicitLocation) {
        return locate(workingDir, explicitLocation).map(SecretsFile::read);
    }

    /** 找密钥文件：显式指定的位置优先，其次按 SEARCH_PATHS 相对工作目录找 */
    static Optional<Path> locate(Path workingDir, String explicitLocation) {
        if (explicitLocation != null && !explicitLocation.isBlank()) {
            Path path = Path.of(explicitLocation);
            return Files.isRegularFile(path) ? Optional.of(path) : Optional.empty();
        }
        for (String relative : SEARCH_PATHS) {
            Path path = workingDir.resolve(relative).normalize();
            if (Files.isRegularFile(path)) {
                return Optional.of(path);
            }
        }
        return Optional.empty();
    }

    /** 文件里认的那些变量；没写的键不会出现，这样它还能落到环境变量上 */
    static Map<String, String> read(Path file) {
        Map<String, String> values = new LinkedHashMap<>();
        for (String line : lines(file)) {
            String text = line.strip();
            if (text.isEmpty() || text.startsWith("#")) {
                continue;
            }
            int separator = text.indexOf('=');
            if (separator <= 0) {
                continue;
            }
            String key = text.substring(0, separator).strip();
            if (PROPERTIES.containsKey(key)) {
                values.put(key, text.substring(separator + 1).strip());
            }
        }
        return values;
    }

    private static List<String> lines(Path file) {
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            // 有的编辑器会在文件开头加 BOM，不去掉的话第一行的键名对不上，会被当成不认识的行悄悄跳过
            if (!lines.isEmpty() && lines.get(0).startsWith("\uFEFF")) {
                lines.set(0, lines.get(0).substring(1));
            }
            return lines;
        } catch (IOException | UncheckedIOException e) {
            // 只带上路径和原因，不带文件内容
            throw new IllegalStateException("读不到大模型密钥文件 " + file + "：" + e.getMessage(), e);
        }
    }

    /** 不启动 Spring 时取某个值（实验代码、连通性检查用），和启动时是同一个规则 */
    public static String resolve(String key) {
        Optional<Map<String, String>> file = load(Path.of("").toAbsolutePath(), System.getenv(FILE_PROPERTY));
        if (file.isEmpty() || !file.get().containsKey(key)) {
            return System.getenv(key);
        }
        return file.get().get(key);
    }

    /** 同上，没有配置时用 fallback */
    public static String resolve(String key, String fallback) {
        String value = resolve(key);
        return value == null || value.isBlank() ? fallback : value;
    }
}
