package com.recruit.biz.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.biz.mapper.CompanyMapper;
import com.recruit.biz.mapper.ResumeMapper;
import com.recruit.common.auth.UserContext;
import com.recruit.common.exception.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 智能助手的数据工具。三件事：
 * 1. 每个角色只看得到、也只用得了自己的查询（求职者查不了 HR 的投递和管理员的平台统计）；
 * 2. 模型给的参数不可信：不在名单里的值当作没填，状态的中文名要对回代码；
 * 3. 查出来的数据是给模型看的一段话，条数有上限，查询出错时给一句说明而不是抛出去
 */
class AssistantToolsTest {

    private static final long ME = 5L;

    private final ApplicationService applicationService = mock(ApplicationService.class);
    private final InterviewService interviewService = mock(InterviewService.class);
    private final JobService jobService = mock(JobService.class);
    private final RecommendationService recommendationService = mock(RecommendationService.class);
    private final StatsService statsService = mock(StatsService.class);
    private final ResumeMapper resumeMapper = mock(ResumeMapper.class);
    private final CompanyMapper companyMapper = mock(CompanyMapper.class);
    private final AssistantTools tools = new AssistantTools(applicationService, interviewService, jobService,
            recommendationService, statsService, resumeMapper, companyMapper);

    @BeforeEach
    void loginAsSeeker() {
        UserContext.set(new UserContext.LoginUser(ME, "seeker", "SEEKER"));
    }

    @AfterEach
    void logout() {
        UserContext.clear();
    }

    private static Map<String, Object> row(Object... pairs) {
        Map<String, Object> row = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            row.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return row;
    }

    @Test
    void eachRoleOnlySeesTheQueriesItMayUse() {
        assertEquals(List.of("my_applications", "my_interviews", "my_profile", "recommend_jobs", "search_jobs", "job_options"),
                tools.specsFor("SEEKER").stream().map(spec -> spec.get("name")).toList());
        assertEquals(List.of("search_jobs", "job_options", "hr_applications", "hr_interviews", "hr_jobs", "hr_stats", "company_profile"),
                tools.specsFor("HR").stream().map(spec -> spec.get("name")).toList());
        assertEquals(List.of("search_jobs", "job_options", "platform_stats"),
                tools.specsFor("ADMIN").stream().map(spec -> spec.get("name")).toList());
        // 每个查询都带着给模型看的说明和参数写法
        assertTrue(tools.specsFor("SEEKER").stream().allMatch(spec ->
                String.valueOf(spec.get("description")).length() > 5 && String.valueOf(spec.get("args")).length() >= 3));

        assertTrue(tools.supports("ADMIN", "platform_stats"));
        assertFalse(tools.supports("SEEKER", "platform_stats"), "平台统计只有管理员能查");
        assertFalse(tools.supports("SEEKER", "hr_applications"), "求职者查不了 HR 收到的投递");
        assertFalse(tools.supports("SEEKER", "不存在"), "模型编出来的名字不算");
        assertFalse(tools.supports("SEEKER", null));
        assertEquals("我的投递", tools.labelOf("my_applications"));
        assertEquals("不认识", tools.labelOf("不认识"));
    }

    @Test
    void aQueryTheRoleMayNotUseIsRefusedEvenIfTheModelChoseIt() {
        BusinessException error = assertThrows(BusinessException.class,
                () -> tools.run("SEEKER", ME, "platform_stats", Map.of()));

        assertEquals(400, error.getCode());
        verify(statsService, org.mockito.Mockito.never()).adminOverview();
    }

    @Test
    void myApplicationsListTheProgressOfEachOne() {
        when(applicationService.myList()).thenReturn(List.of(
                row("jobTitle", "Java后端开发工程师", "companyName", "星辰科技", "status", "VIEWED", "matchScore", 86,
                        "createdAt", LocalDateTime.of(2026, 12, 20, 10, 0)),
                row("jobTitle", "前端开发", "companyName", "云启网络", "status", "SUBMITTED", "matchScore", null,
                        "createdAt", Timestamp.valueOf("2026-12-25 09:30:00"))));

        String all = tools.run("SEEKER", ME, "my_applications", Map.of());

        assertTrue(all.startsWith("我一共投递了 2 个岗位，按状态：已查看 1 条、已投递 1 条。"), all);
        assertTrue(all.contains("最近的 2 条：\n1. Java后端开发工程师（星辰科技）：已查看，匹配分 86，12月20日 10:00投递"), all);
        assertTrue(all.contains("2. 前端开发（云启网络）：已投递，匹配分 还在计算，12月25日 09:30投递"), all);

        // 模型用状态的中文名当参数也对得上；对不上的参数当作没填
        assertTrue(tools.run("SEEKER", ME, "my_applications", Map.of("status", "已查看")).contains("只看「已查看」的有 1 条。"), "中文名");
        assertTrue(tools.run("SEEKER", ME, "my_applications", Map.of("status", "INTERVIEWING")).contains("没有符合条件的记录。"), "代码");
        String bogus = tools.run("SEEKER", ME, "my_applications", Map.of("status", "乱写的"));
        assertTrue(bogus.contains("最近的 2 条") && !bogus.contains("只看"), "乱写的状态当作没填: " + bogus);
    }

    @Test
    void searchJobsKeepsOnlyTheValuesOnTheLists() {
        IPage<Map<String, Object>> page = new Page<>(1, 10);
        page.setTotal(354);
        page.setRecords(List.of(row("title", "前端开发工程师", "companyName", "云启网络", "city", "杭州",
                "salaryMin", 10, "salaryMax", 16, "educationReq", "本科", "experienceReq", "1-3年")));
        when(jobService.publicPage(any(), any(), any(), any(), anyInt(), anyInt())).thenReturn(page);

        String text = tools.run("SEEKER", ME, "search_jobs", Map.of(
                "keyword", "前端", "city", " 杭州 ", "category", "前端开发", "education", "本科", "salary", "火星", "nature", "民营"));

        ArgumentCaptor<JobFilters.Selection> selection = ArgumentCaptor.forClass(JobFilters.Selection.class);
        verify(jobService).publicPage(eq("前端"), eq("杭州"), eq("前端开发"), selection.capture(), eq(1), eq(10));
        assertEquals("本科", selection.getValue().education());
        assertEquals("民营", selection.getValue().nature());
        assertNull(selection.getValue().salary(), "不在名单里的薪资档当作没填");
        assertTrue(text.startsWith("按条件「前端、杭州、前端开发、本科、民营」找到 354 个在招岗位。"), text);
        assertTrue(text.contains("1. 前端开发工程师｜云启网络｜杭州｜10-16K｜本科／1-3年"), text);
    }

    @Test
    void interviewsAreSplitIntoUpcomingAndPast() {
        when(interviewService.myList()).thenReturn(List.of(
                row("jobTitle", "Java后端开发工程师", "companyName", "星辰科技", "status", "COMPLETED", "interviewTime",
                        LocalDateTime.of(2026, 12, 20, 14, 0), "type", "现场"),
                row("jobTitle", "前端开发", "companyName", "云启网络", "status", "SCHEDULED", "interviewTime",
                        LocalDateTime.of(2027, 1, 6, 10, 0), "type", "线上", "location", "腾讯会议"),
                row("jobTitle", "测试工程师", "companyName", "星海科技", "status", "SCHEDULED", "interviewTime",
                        LocalDateTime.of(2027, 1, 4, 15, 30))));

        String upcoming = tools.run("SEEKER", ME, "my_interviews", Map.of());

        assertTrue(upcoming.startsWith("我还有 2 场面试没有进行。\n接下来 2 条："), upcoming);
        // 还没进行的面试按时间从早到晚排
        assertTrue(upcoming.indexOf("测试工程师") < upcoming.indexOf("前端开发"), upcoming);
        assertTrue(upcoming.contains("1. 01月04日 15:30｜测试工程师（星海科技）｜已预约\n"), upcoming);
        assertTrue(upcoming.contains("2. 01月06日 10:00｜前端开发（云启网络）｜已预约｜线上｜腾讯会议"), upcoming);
        assertTrue(tools.run("SEEKER", ME, "my_interviews", Map.of("scope", "过去")).contains("已经结束或取消的面试有 1 场"), "中文名");
        assertTrue(tools.run("SEEKER", ME, "my_interviews", Map.of("scope", "all")).startsWith("我共有 3 场面试。"), "全部");
    }

    @Test
    void recommendationsAndTheProfileExplainWhenThereIsNothing() {
        when(recommendationService.recommend(false)).thenReturn(Map.of(
                "items", List.of(row("title", "Java后端开发工程师", "city", "杭州", "salaryMin", 12, "salaryMax", 20,
                        "score", 92, "reason", "技能对口，有 Spring Boot 经验")),
                "recall", Map.of("total", 354)));
        assertTrue(tools.run("SEEKER", ME, "recommend_jobs", Map.of())
                .startsWith("为我推荐了 1 个岗位（从 354 个在招岗位里选出）：\n1. Java后端开发工程师｜杭州｜12-20K｜推荐分 92｜理由：技能对口"));

        when(recommendationService.recommend(false)).thenThrow(new BusinessException(400, "请先上传简历或完善个人档案"));
        assertEquals("现在还没有岗位推荐：请先上传简历或完善个人档案", tools.run("SEEKER", ME, "recommend_jobs", Map.of()));

        when(resumeMapper.selectOne(any())).thenReturn(null);
        assertTrue(tools.run("SEEKER", ME, "my_profile", Map.of()).startsWith("我还没有上传简历"));
    }

    @Test
    void hrAndAdminNumbersComeFromTheOverviewServices() {
        Map<String, Object> overview = new LinkedHashMap<>();
        overview.put("totalUsers", 76L);
        overview.put("seekerCount", 70L);
        overview.put("hrCount", 5L);
        overview.put("adminCount", 1L);
        overview.put("activeUsers", 75L);
        overview.put("companyCount", 6L);
        overview.put("totalJobs", 421L);
        overview.put("publishedJobs", 352L);
        overview.put("totalApplications", 900L);
        overview.put("totalInterviews", 120L);
        overview.put("totalTalents", 30L);
        overview.put("applicationStatusDist", List.of(row("status", "VIEWED", "cnt", 400L)));
        overview.put("applicationTrend", List.of(row("label", "12-31", "cnt", 12L)));
        when(statsService.adminOverview()).thenReturn(overview);

        String text = tools.run("ADMIN", 1L, "platform_stats", Map.of());

        assertTrue(text.startsWith("平台整体：用户 76（求职者 70、HR 5、管理员 1，其中正常使用 75）；企业 6 家；岗位 421 个（在招 352）；"
                + "投递 900 份；面试 120 场；人才库收藏 30 条。投递状态分布：已查看 400 份。近 7 天的投递：12-31 12 份。"), text);
    }

    @Test
    void aFailingQueryBecomesASentenceInsteadOfAnError() {
        when(applicationService.myList()).thenThrow(new BusinessException(500, "数据库忙"));

        assertEquals("这项数据暂时查不到：数据库忙", tools.run("SEEKER", ME, "my_applications", Map.of()));
    }
}
