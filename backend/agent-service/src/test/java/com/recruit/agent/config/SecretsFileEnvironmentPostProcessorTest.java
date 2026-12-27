package com.recruit.agent.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecretsFileEnvironmentPostProcessorTest {

    @TempDir
    Path temp;

    private final SecretsFileEnvironmentPostProcessor processor = new SecretsFileEnvironmentPostProcessor();

    private Path writeFile(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    // ---------------------------------------------------------------- 解析文件

    @Test
    void readsPlainKeyValueLinesAndSkipsCommentsAndUnknownKeys() throws IOException {
        Path file = writeFile(temp.resolve("secrets.env"), String.join("\n",
                "# 注释行",
                "",
                "   ",
                "LLM_MODEL = glm-5.2 ",
                "LLM_EXTRA_BODY={\"thinking\":{\"type\":\"disabled\"}}",
                "DB_PASSWORD=should-not-be-read",
                "没有等号的一行",
                "=noproject",
                "LLM_API_KEY="));

        Map<String, String> values = SecretsFile.read(file);

        assertEquals(3, values.size());
        assertEquals("glm-5.2", values.get("LLM_MODEL"), "键和值两头的空格都去掉");
        assertEquals("{\"thinking\":{\"type\":\"disabled\"}}", values.get("LLM_EXTRA_BODY"), "值里的等号、冒号、引号原样保留");
        assertEquals("", values.get("LLM_API_KEY"), "留空也是写了一项：表示明确不用");
        assertFalse(values.containsKey("DB_PASSWORD"), "密钥文件里只认大模型相关的变量");
    }

    @Test
    void ignoresAByteOrderMarkAtTheStartOfTheFile() throws IOException {
        Path file = writeFile(temp.resolve("secrets.env"), "\uFEFFLLM_API_KEY=x\n");

        assertEquals("x", SecretsFile.read(file).get("LLM_API_KEY"), "带 BOM 的文件第一行也要能读到");
    }

    @Test
    void failsWithThePathWhenTheFileCannotBeRead() throws IOException {
        // 路径还在，但读不出内容（是个目录）
        Path file = Files.createDirectory(temp.resolve("secrets.env"));

        IllegalStateException error = assertThrows(IllegalStateException.class, () -> SecretsFile.read(file));

        assertTrue(error.getMessage().contains(file.toString()));
        assertFalse(error.getMessage().contains("LLM_API_KEY"), "报错信息里不带文件内容");
    }

    @Test
    void fileVariablesMapOntoTheApplicationYmlPropertyNames() {
        assertEquals(Set.of("LLM_API_KEY", "LLM_BASE_URL", "LLM_MODEL", "LLM_EXTRA_BODY",
                "EMBEDDING_API_KEY", "EMBEDDING_BASE_URL", "EMBEDDING_MODEL"), new HashSet<>(SecretsFile.KEYS));
        assertEquals("llm.api-key", SecretsFile.PROPERTIES.get("LLM_API_KEY"));
        assertEquals("llm.extra-body", SecretsFile.PROPERTIES.get("LLM_EXTRA_BODY"));
        assertEquals("llm.base-url", SecretsFile.PROPERTIES.get("LLM_BASE_URL"));
        assertEquals("embedding.api-key", SecretsFile.PROPERTIES.get("EMBEDDING_API_KEY"));
    }

    // ---------------------------------------------------------------- 找文件

    @Test
    void findsTheFileRelativeToEverySupportedWorkingDirectory() throws IOException {
        Path project = temp.resolve("project");
        Path backend = project.resolve("backend");
        Path file = writeFile(backend.resolve("secrets.env"), "LLM_API_KEY=x");

        assertEquals(Optional.of(file), SecretsFile.locate(backend.resolve("agent-service"), null), "dev-stack / IDEA 从服务目录启动");
        assertEquals(Optional.of(file), SecretsFile.locate(backend, null), "从 backend 目录启动");
        assertEquals(Optional.of(file), SecretsFile.locate(project, null), "从项目根目录启动");
        assertTrue(SecretsFile.locate(temp.resolve("elsewhere"), null).isEmpty(), "都找不到就当没有文件");
    }

    @Test
    void explicitLocationWinsAndAMissingOneMeansNoFile() throws IOException {
        Path file = writeFile(temp.resolve("anywhere/keys.txt"), "LLM_API_KEY=x");
        Path workingDirWithFile = writeFile(temp.resolve("wd/secrets.env"), "LLM_API_KEY=y").getParent();

        assertEquals(Optional.of(file), SecretsFile.locate(workingDirWithFile, file.toString()));
        assertTrue(SecretsFile.locate(workingDirWithFile, temp.resolve("missing.env").toString()).isEmpty(),
                "显式指定了位置就只认它：指向不存在的文件时不退回去找默认位置");
        assertEquals(Optional.of(workingDirWithFile.resolve("secrets.env")), SecretsFile.locate(workingDirWithFile, " "),
                "只写空格等于没有指定");
    }

    // ---------------------------------------------------------------- 放进 Spring 环境

    /** 仿照真实启动时的属性源顺序：命令行 / JVM 参数在前，系统环境变量在后 */
    private static MockEnvironment likeRealBoot(Map<String, Object> variables, Map<String, Object> commandLine) {
        MockEnvironment environment = new MockEnvironment();
        commandLine.forEach((key, value) -> environment.withProperty(key, String.valueOf(value)));
        environment.getPropertySources()
                .addLast(new MapPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, variables));
        return environment;
    }

    @Test
    void fileValuesOverrideEnvironmentVariables() throws IOException {
        writeFile(temp.resolve("backend/secrets.env"), String.join("\n",
                "LLM_API_KEY=from-file",
                "LLM_BASE_URL=https://open.bigmodel.cn/api/paas/v4",
                "LLM_MODEL=glm-5.2",
                "LLM_EXTRA_BODY={\"thinking\":{\"type\":\"disabled\"}}",
                "EMBEDDING_API_KEY="));
        ConfigurableEnvironment environment = likeRealBoot(
                Map.of("LLM_API_KEY", "from-env", "DEEPSEEK_API_KEY", "legacy-env", "EMBEDDING_API_KEY", "from-env",
                        "LLM_BASE_URL", "https://api.deepseek.com"),
                Map.of());

        processor.postProcessEnvironment(environment, temp);

        assertEquals("from-file", environment.getProperty("llm.api-key"));
        assertEquals("https://open.bigmodel.cn/api/paas/v4", environment.getProperty("llm.base-url"));
        assertEquals("glm-5.2", environment.getProperty("llm.model"));
        assertEquals("{\"thinking\":{\"type\":\"disabled\"}}", environment.getProperty("llm.extra-body"));
        assertEquals("", environment.getProperty("embedding.api-key"), "文件里留空：明确不用，不退回环境变量");
        assertEquals(SecretsFile.SOURCE_FILE, environment.getProperty(SecretsFileEnvironmentPostProcessor.SOURCE_PROPERTY));
        // 环境变量本身没被改动，只是被排在后面
        assertEquals("from-env", environment.getPropertySources()
                .get(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME).getProperty("LLM_API_KEY"));
    }

    @Test
    void keysMissingFromTheFileAreLeftToEnvironmentVariables() throws IOException {
        writeFile(temp.resolve("secrets.env"), "LLM_MODEL=glm-5.2\n");
        ConfigurableEnvironment environment = likeRealBoot(
                Map.of("LLM_API_KEY", "from-env", "LLM_MODEL", "deepseek-chat"), Map.of());

        processor.postProcessEnvironment(environment, temp);

        assertEquals("glm-5.2", environment.getProperty("llm.model"));
        assertFalse(environment.getPropertySources().get(SecretsFileEnvironmentPostProcessor.PROPERTY_SOURCE)
                .containsProperty("llm.api-key"), "文件里没写的键不放进去，环境变量才有机会生效");
        assertEquals("from-env", environment.getPropertySources()
                .get(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME).getProperty("LLM_API_KEY"));
        assertEquals(SecretsFile.SOURCE_FILE, environment.getProperty(SecretsFileEnvironmentPostProcessor.SOURCE_PROPERTY));
    }

    @Test
    void commandLineArgumentsOverrideTheFile() throws IOException {
        writeFile(temp.resolve("secrets.env"), "LLM_API_KEY=from-file\nLLM_MODEL=glm-5.2\n");
        ConfigurableEnvironment environment = likeRealBoot(Map.of("LLM_API_KEY", "from-env"), Map.of("llm.model", "cli-model"));

        processor.postProcessEnvironment(environment, temp);

        assertEquals("cli-model", environment.getProperty("llm.model"), "命令行参数在最前面，可以临时盖过文件");
        assertEquals("from-file", environment.getProperty("llm.api-key"));
        var names = environment.getPropertySources().stream().map(PropertySource::getName).toList();
        assertEquals(List.of("mockProperties", SecretsFileEnvironmentPostProcessor.PROPERTY_SOURCE,
                StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME), names, "文件这一层夹在命令行参数和环境变量之间");
    }

    @Test
    void withoutTheFileOnlyTheSourceMarkerIsAdded() {
        ConfigurableEnvironment withKey = likeRealBoot(Map.of("LLM_API_KEY", "from-env", "LLM_MODEL", "deepseek-chat"), Map.of());
        processor.postProcessEnvironment(withKey, temp);
        assertFalse(withKey.getPropertySources().get(SecretsFileEnvironmentPostProcessor.PROPERTY_SOURCE).containsProperty("llm.api-key"),
                "没有文件时不放任何配置，环境变量照常生效");
        assertEquals("from-env", withKey.getPropertySources()
                .get(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME).getProperty("LLM_API_KEY"));
        assertEquals(SecretsFile.SOURCE_ENV, withKey.getProperty(SecretsFileEnvironmentPostProcessor.SOURCE_PROPERTY));

        ConfigurableEnvironment legacyKey = likeRealBoot(Map.of("DEEPSEEK_API_KEY", "legacy-env"), Map.of());
        processor.postProcessEnvironment(legacyKey, temp);
        assertEquals(SecretsFile.SOURCE_ENV, legacyKey.getProperty(SecretsFileEnvironmentPostProcessor.SOURCE_PROPERTY), "旧名字的变量也算配了");

        ConfigurableEnvironment blankKey = likeRealBoot(Map.of("LLM_API_KEY", "  "), Map.of());
        processor.postProcessEnvironment(blankKey, temp);
        assertEquals(SecretsFile.SOURCE_NONE, blankKey.getProperty(SecretsFileEnvironmentPostProcessor.SOURCE_PROPERTY), "只有空白等于没配");

        ConfigurableEnvironment nothing = likeRealBoot(Map.of(), Map.of());
        processor.postProcessEnvironment(nothing, temp);
        assertNull(nothing.getProperty("llm.api-key"));
        assertEquals(SecretsFile.SOURCE_NONE, nothing.getProperty(SecretsFileEnvironmentPostProcessor.SOURCE_PROPERTY));
    }

    @Test
    void runsBeforeApplicationYmlIsLoaded() {
        assertTrue(processor.getOrder() < ConfigDataEnvironmentPostProcessor.ORDER);
    }
}
