package com.recruit.agent.client;

import org.springframework.util.StringUtils;

import java.util.regex.Pattern;

/**
 * 把文本里可能带出来的 Key 擦掉。服务商的报错里有时会原样带回 Key（比如 Key 填错时的提示），
 * 而这类报错会显示到管理页面的“测试连接”结果里，所以显示之前先过一遍这里
 */
public final class KeyRedactor {

    /** 长得像 Key 的串：sk- 开头的，或者“一长串.一长串”写法的 */
    private static final Pattern LOOKS_LIKE_KEY = Pattern.compile("(?i)sk-[a-z0-9]{10,}|[a-z0-9]{16,}\\.[a-z0-9]{8,}");

    private KeyRedactor() {
    }

    /** 把 secrets 里出现过的原样换成星号，再把长得像 Key 的串也换掉；text 为 null 时返回 null */
    public static String redact(String text, String... secrets) {
        if (text == null) {
            return null;
        }
        String out = text;
        for (String secret : secrets == null ? new String[0] : secrets) {
            if (StringUtils.hasText(secret) && out.contains(secret)) {
                out = out.replace(secret, "***");
            }
        }
        return LOOKS_LIKE_KEY.matcher(out).replaceAll("***");
    }
}
