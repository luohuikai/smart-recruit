package com.recruit.biz.util;

import com.baomidou.mybatisplus.core.metadata.IPage;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 将 MyBatis 查询返回的 Map 中的下划线字段名转换为驼峰命名
 */
public class CamelMapUtil {

    private static final Pattern UNDERSCORE = Pattern.compile("_([a-z0-9])");

    public static Map<String, Object> camel(Map<String, Object> map) {
        if (map == null) {
            return null;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            result.put(toCamel(entry.getKey()), entry.getValue());
        }
        return result;
    }

    public static List<Map<String, Object>> camelList(List<Map<String, Object>> list) {
        List<Map<String, Object>> result = new ArrayList<>();
        if (list == null) {
            return result;
        }
        for (Map<String, Object> map : list) {
            result.add(camel(map));
        }
        return result;
    }

    public static IPage<Map<String, Object>> camelPage(IPage<Map<String, Object>> page) {
        page.setRecords(camelList(page.getRecords()));
        return page;
    }

    private static String toCamel(String key) {
        if (key == null || key.indexOf('_') < 0) {
            return key;
        }
        Matcher matcher = UNDERSCORE.matcher(key);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(sb, matcher.group(1).toUpperCase());
        }
        matcher.appendTail(sb);
        return sb.toString();
    }
}
