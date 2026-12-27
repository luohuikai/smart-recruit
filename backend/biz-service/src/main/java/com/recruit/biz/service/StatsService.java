package com.recruit.biz.service;

import com.recruit.biz.mapper.ApplicationMapper;
import com.recruit.biz.mapper.StatsMapper;
import com.recruit.biz.util.CamelMapUtil;
import com.recruit.common.auth.UserContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 招聘统计分析服务。
 * 看板上每个数字原来各查一次（HR 看板 13 条语句、管理员看板 13 条）；现在同一块面板上的计数由 StatsMapper 一条语句取回，
 * 一个看板是 4 条（HR）和 3 条（管理员）语句。
 */
@Service
@RequiredArgsConstructor
public class StatsService {

    /** HR 看板上的数字，顺序就是页面上的顺序 */
    private static final List<String> HR_NUMBERS = List.of("totalJobs", "publishedJobs", "closedJobs", "draftJobs",
            "totalApplications", "offerCount", "totalInterviews", "completedInterviews", "scheduledInterviews", "talentCount");
    /** 管理员看板上的数字 */
    private static final List<String> ADMIN_NUMBERS = List.of("totalUsers", "seekerCount", "hrCount", "adminCount",
            "activeUsers", "companyCount", "totalJobs", "publishedJobs", "totalApplications", "totalInterviews", "totalTalents");

    private final StatsMapper statsMapper;
    private final ApplicationMapper applicationMapper;

    /** HR 招聘看板：数字一条、投递状态分布一条、近 7 天趋势一条、投递最多的岗位一条 */
    public Map<String, Object> hrOverview() {
        Long hrId = UserContext.userId();
        Map<String, Object> result = numbers(statsMapper.hrHeadline(hrId), HR_NUMBERS);
        result.put("applicationStatusDist", CamelMapUtil.camelList(applicationMapper.countByStatusForHr(hrId)));
        result.put("applicationTrend", fillTrend(applicationMapper.countDailyLast7DaysForHr(hrId)));
        result.put("topJobs", CamelMapUtil.camelList(applicationMapper.topJobsForHr(hrId)));
        return result;
    }

    /** 管理员全局统计：数字一条、投递状态分布一条、近 7 天趋势一条 */
    public Map<String, Object> adminOverview() {
        Map<String, Object> result = numbers(statsMapper.adminHeadline(), ADMIN_NUMBERS);
        result.put("applicationStatusDist", CamelMapUtil.camelList(applicationMapper.countByStatus()));
        result.put("applicationTrend", fillTrend(applicationMapper.countDailyLast7Days()));
        return result;
    }

    /** 按固定顺序取出各项计数；列名大小写不同的返回也认（有的数据库把列名改成大写），没有的记 0 */
    private static Map<String, Object> numbers(Map<String, Object> row, List<String> keys) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (String key : keys) {
            Object value = row == null ? null : row.get(key);
            if (value == null && row != null) {
                value = row.get(key.toUpperCase());
            }
            result.put(key, value instanceof Number n ? n.longValue() : 0L);
        }
        return result;
    }

    /** 近 7 天投递趋势（无数据的日期补 0） */
    private List<Map<String, Object>> fillTrend(List<Map<String, Object>> rows) {
        Map<String, Long> byLabel = new HashMap<>();
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                Object label = row.get("label") != null ? row.get("label") : row.get("LABEL");
                Object cnt = row.get("cnt") != null ? row.get("cnt") : row.get("CNT");
                if (label != null) {
                    byLabel.put(String.valueOf(label), cnt instanceof Number n ? n.longValue() : 0L);
                }
            }
        }
        List<Map<String, Object>> result = new ArrayList<>();
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("MM-dd");
        for (int i = 6; i >= 0; i--) {
            String label = LocalDate.now().minusDays(i).format(fmt);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("label", label);
            item.put("cnt", byLabel.getOrDefault(label, 0L));
            result.add(item);
        }
        return result;
    }
}
