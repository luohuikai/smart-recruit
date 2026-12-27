package com.recruit.biz.service;

import com.recruit.biz.mapper.ApplicationMapper;
import com.recruit.biz.mapper.StatsMapper;
import com.recruit.common.auth.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * 看板的数字一条语句取回：返回的键和值要和原来逐个 COUNT 时一样（页面直接按这些键取数），
 * 并且一个看板只查固定的几条语句。
 */
class StatsServiceTest {

    private static final long HR = 7L;

    private final StatsMapper statsMapper = mock(StatsMapper.class);
    private final ApplicationMapper applicationMapper = mock(ApplicationMapper.class);
    private final StatsService service = new StatsService(statsMapper, applicationMapper);

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void hrOverviewKeepsTheSameKeysAsBeforeWithFourQueries() {
        UserContext.set(new UserContext.LoginUser(HR, "hr", "HR"));
        Map<String, Object> headline = new LinkedHashMap<>();
        headline.put("totalJobs", 3L);
        headline.put("publishedJobs", 2L);
        headline.put("offerCount", 5L);
        headline.put("talentCount", 1L);
        when(statsMapper.hrHeadline(HR)).thenReturn(headline);
        when(applicationMapper.countByStatusForHr(HR)).thenReturn(List.of(Map.of("status", "SUBMITTED", "cnt", 9L)));
        when(applicationMapper.topJobsForHr(HR)).thenReturn(List.of(Map.of("title", "Java后端开发工程师", "cnt", 4L)));

        Map<String, Object> result = service.hrOverview();

        assertEquals(List.of("totalJobs", "publishedJobs", "closedJobs", "draftJobs", "totalApplications", "offerCount",
                "totalInterviews", "completedInterviews", "scheduledInterviews", "talentCount",
                "applicationStatusDist", "applicationTrend", "topJobs"), List.copyOf(result.keySet()));
        assertEquals(3L, result.get("totalJobs"));
        assertEquals(2L, result.get("publishedJobs"));
        assertEquals(5L, result.get("offerCount"));
        assertEquals(1L, result.get("talentCount"));
        assertEquals(0L, result.get("closedJobs"), "没有返回的列记 0");
        assertEquals(0L, result.get("scheduledInterviews"));
        assertEquals(List.of(Map.of("status", "SUBMITTED", "cnt", 9L)), result.get("applicationStatusDist"));
        assertEquals(List.of(Map.of("title", "Java后端开发工程师", "cnt", 4L)), result.get("topJobs"));
        assertEquals(7, ((List<?>) result.get("applicationTrend")).size());

        verify(statsMapper, times(1)).hrHeadline(HR);
        verify(applicationMapper, times(1)).countByStatusForHr(HR);
        verify(applicationMapper, times(1)).countDailyLast7DaysForHr(HR);
        verify(applicationMapper, times(1)).topJobsForHr(HR);
        verifyNoMoreInteractions(statsMapper, applicationMapper);
    }

    @Test
    void adminOverviewKeepsTheSameKeysAsBeforeWithThreeQueries() {
        Map<String, Object> headline = Map.ofEntries(
                Map.entry("TOTALUSERS", 100L), Map.entry("SEEKERCOUNT", 80L), Map.entry("HRCOUNT", 6L),
                Map.entry("ADMINCOUNT", 1L), Map.entry("ACTIVEUSERS", 98L), Map.entry("COMPANYCOUNT", 6L),
                Map.entry("TOTALJOBS", 423L), Map.entry("PUBLISHEDJOBS", 352L), Map.entry("TOTALAPPLICATIONS", 500L),
                Map.entry("TOTALINTERVIEWS", 120L), Map.entry("TOTALTALENTS", 30L));
        when(statsMapper.adminHeadline()).thenReturn(headline);

        Map<String, Object> result = service.adminOverview();

        assertEquals(List.of("totalUsers", "seekerCount", "hrCount", "adminCount", "activeUsers", "companyCount",
                "totalJobs", "publishedJobs", "totalApplications", "totalInterviews", "totalTalents",
                "applicationStatusDist", "applicationTrend"), List.copyOf(result.keySet()));
        assertEquals(100L, result.get("totalUsers"), "列名被数据库改成大写也认");
        assertEquals(352L, result.get("publishedJobs"));
        assertEquals(30L, result.get("totalTalents"));

        verify(statsMapper, times(1)).adminHeadline();
        verify(applicationMapper, times(1)).countByStatus();
        verify(applicationMapper, times(1)).countDailyLast7Days();
        verifyNoMoreInteractions(statsMapper, applicationMapper);
    }

    @Test
    void aMissingHeadlineRowStillGivesZeros() {
        when(statsMapper.adminHeadline()).thenReturn(null);
        when(applicationMapper.countByStatus()).thenReturn(null);
        when(applicationMapper.countDailyLast7Days()).thenReturn(null);

        Map<String, Object> result = service.adminOverview();

        assertEquals(0L, result.get("totalUsers"));
        assertEquals(0L, result.get("totalTalents"));
        assertEquals(List.of(), result.get("applicationStatusDist"));
        assertEquals(7, ((List<?>) result.get("applicationTrend")).size());
        verify(applicationMapper, never()).countByStatusForHr(any());
    }
}
