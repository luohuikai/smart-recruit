package com.recruit.agent.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.StandardEnvironment;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 启动时把 backend/secrets.env 里的值放进配置：LLM_API_KEY → llm.api-key（和 application.yml 里同名），
 * 位置排在系统环境变量之前。于是取值顺序是：命令行参数 / JVM -D 参数 → 文件 → 同名环境变量 → yml 里的默认值。
 * 文件里写了的以文件为准，没写的（或没有这个文件时）才用环境变量；命令行参数还能临时盖过文件，方便换一个模型试。
 *
 * 为什么要直接用 llm.api-key 这个名字、还要排在环境变量前面：Spring 取配置时做宽松匹配，
 * 环境变量 LLM_BASE_URL 本来就是 llm.base-url 这个配置项的别名，会排在 yml 前面直接把值定下来，
 * yml 里写的 ${...} 取值顺序管不到它。
 *
 * 文件格式和支持的变量见 {@link SecretsFile}；注册在 META-INF/spring.factories。
 * 另外写入属性 secrets.source（file / env / none），AI 状态接口据此显示配置从哪来。
 */
public class SecretsFileEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    public static final String SOURCE_PROPERTY = "secrets.source";
    static final String PROPERTY_SOURCE = "secretsFile";
    /** 环境变量里出现任意一个，就算配了大模型 */
    private static final String[] KEY_VARIABLES = {"LLM_API_KEY", "DEEPSEEK_API_KEY"};

    @Override
    public int getOrder() {
        // 要排在 ConfigDataEnvironmentPostProcessor（读 application.yml 的那个）前面，yml 和环境变量之间才插得进文件这一层
        return Ordered.HIGHEST_PRECEDENCE + 5;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        postProcessEnvironment(environment, Path.of("").toAbsolutePath());
    }

    void postProcessEnvironment(ConfigurableEnvironment environment, Path workingDir) {
        Map<String, Object> values = new LinkedHashMap<>();
        String source = SecretsFile.SOURCE_ENV;
        Optional<Map<String, String>> file = SecretsFile.load(workingDir, environment.getProperty(SecretsFile.FILE_PROPERTY));
        if (file.isPresent()) {
            file.get().forEach((key, value) -> values.put(SecretsFile.PROPERTIES.get(key), value));
            source = SecretsFile.SOURCE_FILE;
        } else if (!hasKeyVariable(environment)) {
            source = SecretsFile.SOURCE_NONE;
        }
        values.put(SOURCE_PROPERTY, source);
        addAboveEnvironmentVariables(environment, new MapPropertySource(PROPERTY_SOURCE, values));
    }

    /** 放在系统环境变量之前：文件盖过环境变量，但盖不过命令行参数和 JVM -D 参数（它们在更前面） */
    private static void addAboveEnvironmentVariables(ConfigurableEnvironment environment, MapPropertySource propertySource) {
        MutablePropertySources sources = environment.getPropertySources();
        if (sources.contains(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME)) {
            sources.addBefore(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, propertySource);
        } else {
            // 没有环境变量这一层（只会出现在非正常的启动方式里）：放到最前面，至少保证盖得过 yml
            sources.addFirst(propertySource);
        }
    }

    private static boolean hasKeyVariable(ConfigurableEnvironment environment) {
        for (String variable : KEY_VARIABLES) {
            String value = environment.getProperty(variable);
            if (value != null && !value.isBlank()) {
                return true;
            }
        }
        return false;
    }
}
