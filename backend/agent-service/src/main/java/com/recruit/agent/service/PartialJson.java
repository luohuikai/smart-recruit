package com.recruit.agent.service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从还没写完的 JSON 文本里取某个字符串字段“到目前为止”的值。
 *
 * 模型的回复是 {"action": "probe", "message": "面试官的话"}，流式返回时一次只到几个字；
 * 页面要边生成边显示，就得能从半截文本里把 message 里已经出来的字拿出来。
 * 字段还没开始、或者值不是字符串时返回空串。转义（换行、引号、四位十六进制的 unicode 码点）边取边还原，写了一半的转义先不显示。
 */
public final class PartialJson {

    private PartialJson() {
    }

    public static String partialString(String raw, String key) {
        if (raw == null || raw.isEmpty() || key == null || key.isEmpty()) {
            return "";
        }
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:").matcher(raw);
        if (!matcher.find()) {
            return "";
        }
        int quote = -1;
        for (int i = matcher.end(); i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '"') {
                quote = i;
                break;
            }
            if (!Character.isWhitespace(c)) {
                // 值不是以引号开头的（数字、对象、true……），不往外取
                return "";
            }
        }
        if (quote < 0) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (int i = quote + 1; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '"') {
                break;
            }
            if (c != '\\') {
                out.append(c);
                continue;
            }
            // 转义序列
            if (i + 1 >= raw.length()) {
                break;
            }
            char next = raw.charAt(i + 1);
            switch (next) {
                case 'n' -> out.append('\n');
                case 't' -> out.append('\t');
                case 'r' -> out.append('\r');
                case 'b' -> out.append('\b');
                case 'f' -> out.append('\f');
                case 'u' -> {
                    if (i + 5 >= raw.length()) {
                        // unicode 码点转义还没写全，等下一片
                        return out.toString();
                    }
                    try {
                        out.append((char) Integer.parseInt(raw.substring(i + 2, i + 6), 16));
                    } catch (NumberFormatException e) {
                        return out.toString();
                    }
                    i += 4;
                }
                default -> out.append(next);
            }
            i++;
        }
        return out.toString();
    }
}
