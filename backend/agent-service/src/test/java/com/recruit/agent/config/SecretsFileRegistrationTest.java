package com.recruit.agent.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.StringJoiner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 真的启动一个最小的 Spring 环境（不启用自动配置，不连数据库、不注册到 Nacos），
 * 核对 spring.factories 里的登记生效，以及在真实启动的取值过程里“文件盖过环境变量”成立——
 * 单测里用不完整的属性源模拟不出来：Spring 取配置时做宽松匹配，环境变量 LLM_BASE_URL 本身就是 llm.base-url 的别名。
 * 这台机器的环境变量里可能配着真实的 Key，所以文件用临时目录里的一份假文件，断言失败的信息里也不带任何配置值。
 */
class SecretsFileRegistrationTest {

    private static final String FAKE_KEY = "fake-key-for-test";

    /** 空配置类：只用来触发 Spring Boot 的启动流程 */
    private static class EmptyConfig {
    }

    private static ConfigurableApplicationContext boot(String... args) {
        return new SpringApplicationBuilder(EmptyConfig.class)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .logStartupInfo(false)
                .run(args);
    }

    private static Path fakeSecrets(Path temp) throws IOException {
        Path file = temp.resolve("secrets.env");
        Files.writeString(file, String.join("\n",
                "LLM_API_KEY=" + FAKE_KEY,
                "LLM_BASE_URL=https://example.invalid/v1",
                "LLM_MODEL=test-model",
                "LLM_EXTRA_BODY={\"thinking\":{\"type\":\"disabled\"}}",
                "EMBEDDING_API_KEY="), StandardCharsets.UTF_8);
        return file;
    }

    @Test
    void fileWinsOverEnvironmentVariables(@TempDir Path temp) throws IOException {
        try (ConfigurableApplicationContext context = boot("--SECRETS_FILE=" + fakeSecrets(temp).toAbsolutePath())) {
            ConfigurableEnvironment env = context.getEnvironment();
            String names = sourceNames(env);

            assertEquals(SecretsFile.SOURCE_FILE,
                    env.getProperty(SecretsFileEnvironmentPostProcessor.SOURCE_PROPERTY), "配置来源；属性源：" + names);
            assertEquals("https://example.invalid/v1", env.getProperty("llm.base-url"), "属性源：" + names);
            assertEquals("test-model", env.getProperty("llm.model"), "属性源：" + names);
            assertEquals("{\"thinking\":{\"type\":\"disabled\"}}", env.getProperty("llm.extra-body"));
            assertTrue(FAKE_KEY.equals(env.getProperty("llm.api-key")),
                    "llm.api-key 应该取文件里的值（环境变量里即使有 Key 也不能盖过文件）；属性源：" + names);
            assertEquals("", env.getProperty("embedding.api-key"), "文件里留空：不退回环境变量，也不取 yml 的默认值");
        }
    }

    @Test
    void commandLineStillOverridesTheFile(@TempDir Path temp) throws IOException {
        try (ConfigurableApplicationContext context = boot("--SECRETS_FILE=" + fakeSecrets(temp).toAbsolutePath(),
                "--llm.model=cli-model")) {
            ConfigurableEnvironment env = context.getEnvironment();

            assertEquals("cli-model", env.getProperty("llm.model"), "命令行参数在更前面，可以临时盖过文件");
            assertEquals("https://example.invalid/v1", env.getProperty("llm.base-url"), "其它项仍然来自文件");
        }
    }

    @Test
    void explicitlyMissingFileMeansNoFileEvenIfTheDefaultLocationHasOne(@TempDir Path temp) {
        try (ConfigurableApplicationContext context = boot("--SECRETS_FILE=" + temp.resolve("missing.env"))) {
            ConfigurableEnvironment env = context.getEnvironment();
            String source = env.getProperty(SecretsFileEnvironmentPostProcessor.SOURCE_PROPERTY);

            // 这台机器的环境变量里有没有 Key 不确定，所以只断言“没有按文件来”
            assertNotEquals(SecretsFile.SOURCE_FILE, source, "配置来源应该是 env 或 none；属性源：" + sourceNames(env));
            PropertySource<?> fromFile = env.getPropertySources().get(SecretsFileEnvironmentPostProcessor.PROPERTY_SOURCE);
            assertTrue(fromFile == null || !fromFile.containsProperty("llm.api-key"), "显式指定的文件不存在时，不退回去读默认位置");
            assertFalse(FAKE_KEY.equals(env.getProperty("llm.api-key")));
            assertFalse("test-model".equals(env.getProperty("llm.model")));
        }
    }

    /** 各属性源的名称，标出哪些里面有大模型的地址或 Key（只看有没有，不取值） */
    private static String sourceNames(ConfigurableEnvironment env) {
        StringJoiner names = new StringJoiner(", ");
        for (PropertySource<?> source : env.getPropertySources()) {
            String mark = "";
            for (String key : new String[] {"llm.base-url", "llm.api-key", "LLM_BASE_URL", "LLM_API_KEY"}) {
                if (source.containsProperty(key)) {
                    mark += " [" + key + "]";
                }
            }
            names.add(source.getName() + mark);
        }
        return names.toString();
    }
}
