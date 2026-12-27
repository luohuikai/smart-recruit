package com.recruit.biz.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.biz.dto.JobRequest;
import com.recruit.biz.entity.Company;
import com.recruit.biz.entity.Job;
import com.recruit.biz.feign.AgentFeignClient;
import com.recruit.biz.mapper.ApplicationMapper;
import com.recruit.biz.mapper.CompanyMapper;
import com.recruit.biz.mapper.JobMapper;
import com.recruit.common.auth.UserContext;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.result.Result;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HR 发布岗位时的职位类别和岗位介绍：类别必须是类别列表里的写法（推荐召回按它筛岗位）；
 * 岗位介绍保存前经过整理，来源标记只在有内容时才存
 */
class JobServiceTest {

    private final JobMapper jobMapper = mock(JobMapper.class);
    private final CompanyMapper companyMapper = mock(CompanyMapper.class);
    private final ApplicationMapper applicationMapper = mock(ApplicationMapper.class);
    private final AgentFeignClient agentFeignClient = mock(AgentFeignClient.class);
    private final JobViewCounter viewCounter = mock(JobViewCounter.class);
    private final JobService service = new JobService(jobMapper, companyMapper, applicationMapper, agentFeignClient, viewCounter);

    private static JobRequest request(String category) {
        return new JobRequest("Java后端开发工程师", category, "杭州", 12, 20, "全职", "本科", "1-3年", 1,
                "Java,Spring Boot,MySQL", "负责后端服务的设计与开发", "熟悉 Spring Boot",
                null, null, null, null, "PUBLISHED", null);
    }

    /** title 到 requirements 取一个填好了的 Java 岗位，岗位介绍四块和来源由参数给 */
    private static JobRequest detail(List<String> highlights, List<String> keywords, String lookingFor,
                                     List<String> responsibilities, String status, String source) {
        return new JobRequest("Java后端开发工程师", null, "杭州", 12, 20, "全职", "本科", "1-3年", 1,
                "Java,Spring Boot,MySQL", "负责后端服务的设计与开发；参与微服务架构搭建", "熟悉 Spring Boot",
                highlights, keywords, lookingFor, responsibilities, status, source);
    }

    @BeforeEach
    void hr() {
        UserContext.set(new UserContext.LoginUser(5L, "hr", "HR"));
        Company company = new Company();
        company.setId(3L);
        when(companyMapper.selectOne(any())).thenReturn(company);
        // 默认当作“今天第一次看”，浏览量的行为和原来一样；去重的用例自己改这个返回值
        when(viewCounter.firstViewToday(any(), any())).thenReturn(true);
    }

    @AfterEach
    void clearUser() {
        UserContext.clear();
    }

    @Test
    void theCategoryMustBeOneOfTheKnownOnes() {
        service.create(request(" 后端开发 "));
        // 没选、或写了列表里没有的类别：留空，而不是把随便写的字存进去
        service.create(request("随便写的"));
        service.create(request(null));

        ArgumentCaptor<Job> saved = ArgumentCaptor.forClass(Job.class);
        verify(jobMapper, times(3)).insert(saved.capture());
        assertEquals("后端开发", saved.getAllValues().get(0).getCategory());
        assertNull(saved.getAllValues().get(1).getCategory());
        assertNull(saved.getAllValues().get(2).getCategory());
    }

    @Test
    void theJobDetailIsCleanedBeforeSavingAndKeepsItsSourceOnlyWhenValid() {
        // HR 自己写的内容不过“对照原文”那一关（那是给模型输出的），但序号、重复、太短的一句照样整理掉
        service.create(detail(List.of("1. 招聘平台开发；", "招聘平台开发", "弹性办公，下午茶"), List.of("Java", "Java", "MySQL"),
                "太短", List.of("负责后端服务的设计与开发", "参与微服务架构搭建"), "PUBLISHED", "MODEL"));
        // 来源取值不认识：内容照存，来源留空
        service.create(detail(List.of("招聘平台开发"), null, null, null, "PUBLISHED", "whatever"));
        // 没有岗位介绍却带了来源：来源不留
        service.create(detail(null, List.of(), "  ", null, "PUBLISHED", "MODEL"));

        ArgumentCaptor<Job> saved = ArgumentCaptor.forClass(Job.class);
        verify(jobMapper, times(3)).insert(saved.capture());
        Job first = saved.getAllValues().get(0);
        assertEquals("[\"招聘平台开发\",\"弹性办公，下午茶\"]", first.getHighlightsJson());
        assertEquals("[\"Java\",\"MySQL\"]", first.getKeywordsJson());
        assertNull(first.getLookingFor(), "不足 10 个字的一句不成一段话");
        assertEquals("[\"负责后端服务的设计与开发\",\"参与微服务架构搭建\"]", first.getResponsibilitiesJson());
        assertEquals("MODEL", first.getDetailSource());
        assertEquals("[\"招聘平台开发\"]", saved.getAllValues().get(1).getHighlightsJson());
        assertNull(saved.getAllValues().get(1).getDetailSource());
        Job third = saved.getAllValues().get(2);
        assertNull(third.getHighlightsJson());
        assertNull(third.getKeywordsJson());
        assertNull(third.getDetailSource());
    }

    @Test
    void theDetailPageGetsListsInsteadOfJsonStrings() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", 7L);
        row.put("title", "Java后端开发工程师");
        row.put("viewCount", 3);
        row.put("highlightsJson", "[\"招聘平台开发\",\"微服务架构搭建\"]");
        row.put("keywordsJson", "不是合法的 JSON");
        row.put("lookingFor", "你应有 1-3 年 Java 开发经验。");
        row.put("responsibilitiesJson", "[\"负责后端服务的设计与开发\"]");
        row.put("detailSource", "MODEL");
        when(jobMapper.selectDetailById(7L)).thenReturn(row);

        Map<String, Object> detail = service.detail(7L);

        assertEquals(List.of("招聘平台开发", "微服务架构搭建"), detail.get("highlights"));
        assertEquals(List.of(), detail.get("keywords"), "存库的 JSON 坏了按空列表处理，页面不报错");
        assertEquals(List.of("负责后端服务的设计与开发"), detail.get("responsibilities"));
        assertEquals("你应有 1-3 年 Java 开发经验。", detail.get("lookingFor"));
        assertEquals("MODEL", detail.get("detailSource"));
        assertFalse(detail.containsKey("highlightsJson") || detail.containsKey("responsibilitiesJson"),
                "原始的 JSON 字符串不再返回");
        assertEquals(4, detail.get("viewCount"));
    }

    /** 浏览量每人每岗位每天只加一次：第二次打开详情不再写库，页面上的数字也不再加一 */
    @Test
    void viewingTheSameJobAgainTheSameDayDoesNotIncreaseTheViewCount() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", 7L);
        row.put("viewCount", 10);
        when(jobMapper.selectDetailById(7L)).thenReturn(row);
        when(viewCounter.firstViewToday(7L, 5L)).thenReturn(false);

        Map<String, Object> detail = service.detail(7L);

        verify(viewCounter).firstViewToday(7L, 5L);
        verify(jobMapper, never()).update(any(), any());
        assertEquals(10, detail.get("viewCount"), "不是今天第一次看，数字不变");
    }

    @Test
    void theViewCountIsIncreasedOnlyForTheFirstViewOfTheDay() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", 7L);
        row.put("viewCount", 10);
        when(jobMapper.selectDetailById(7L)).thenReturn(row);

        Map<String, Object> detail = service.detail(7L);

        verify(jobMapper, times(1)).update(isNull(), any());
        assertEquals(11, detail.get("viewCount"));
    }

    @Test
    void listsDoNotCarryTheJobDetail() {
        Page<Map<String, Object>> page = new Page<>(1, 10);
        List<Map<String, Object>> records = new ArrayList<>();
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", 7L);
        row.put("title", "Java后端开发工程师");
        row.put("highlightsJson", "[\"a\"]");
        row.put("keywordsJson", "[\"b\"]");
        row.put("lookingFor", "你……");
        row.put("responsibilitiesJson", "[\"c\"]");
        row.put("detailSource", "MODEL");
        records.add(row);
        page.setRecords(records);
        when(jobMapper.selectPublishedPage(any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(page);

        Map<String, Object> listed = service.publicPage(null, null, null, JobFilters.Selection.of(null, null, null, null), 1, 10)
                .getRecords().get(0);

        // 岗位介绍只在详情页用；来源标记没有内容相伴也不该出现在列表里
        assertEquals(2, listed.size());
        assertEquals(7L, listed.get("id"));
        assertEquals("Java后端开发工程师", listed.get("title"));
    }

    @Test
    void theJobListCanBeFilteredByCategoryAndByTheFourPanelFilters() {
        when(jobMapper.selectPublishedPage(any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(new Page<>(1, 10));

        service.publicPage("Java", "杭州", "后端开发",
                JobFilters.Selection.of("本科", "fresh", "10-20", "民营"), 2, 6);

        // 职位类别和筛选面板的四个条件原样交给查询：首页的类别快捷入口和筛选面板靠它们
        verify(jobMapper).selectPublishedPage(any(), eq("Java"), eq("杭州"), eq("后端开发"),
                eq("本科"), eq("fresh"), eq("10-20"), eq("民营"));
    }

    @Test
    void anUnknownFilterValueIsRejectedBeforeTheQuery() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.publicPage(null, null, null, JobFilters.Selection.of("中专", null, null, null), 1, 10));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("学历"));

        assertThrows(BusinessException.class,
                () -> service.publicPage(null, null, null, JobFilters.Selection.of(null, "3年", null, null), 1, 10));
        assertThrows(BusinessException.class,
                () -> service.publicPage(null, null, null, JobFilters.Selection.of(null, null, "50-60", null), 1, 10));
        assertThrows(BusinessException.class,
                () -> service.publicPage(null, null, null, JobFilters.Selection.of(null, null, null, "世界五百强"), 1, 10));
        verify(jobMapper, never()).selectPublishedPage(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void blankFilterValuesMeanNotSelected() {
        JobFilters.Selection selection = JobFilters.Selection.of(" ", "", null, "");

        assertEquals(null, selection.education());
        assertEquals(null, selection.nature());
        assertEquals(0, selection.count());
        assertEquals(4, JobFilters.Selection.of("不限", "any", "lt10", "国企").count());
    }

    @Test
    void theFilterPanelListsEveryOptionWithItsCount() {
        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("total", 352L);
        counts.put("eduBachelor", 187);
        counts.put("expFresh", 39);
        counts.put("sal10to20", 241);
        counts.put("natPrivate", 0);
        when(jobMapper.selectFilterCounts(null, "杭州", null)).thenReturn(counts);

        Map<String, Object> panel = service.filterPanel(null, "杭州", null);

        verify(jobMapper).selectFilterCounts(null, "杭州", null);
        assertEquals(352L, panel.get("total"));
        assertEquals(List.of("total", "education", "experience", "salary", "nature"), List.copyOf(panel.keySet()));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> education = (List<Map<String, Object>>) panel.get("education");
        assertEquals(Map.of("value", "不限", "label", "无学历要求", "count", 0L), education.get(0), "没有计数的选项记 0");
        assertEquals(Map.of("value", "本科", "label", "本科", "count", 187L), education.get(2));
        assertEquals(5, education.size());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> experience = (List<Map<String, Object>>) panel.get("experience");
        assertEquals(Map.of("value", "fresh", "label", "在校生 / 应届生", "count", 39L), experience.get(0));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> salary = (List<Map<String, Object>>) panel.get("salary");
        assertEquals(List.of("10K 以下", "10–20K", "20–30K", "30K 以上"),
                salary.stream().map(option -> option.get("label")).toList());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> nature = (List<Map<String, Object>>) panel.get("nature");
        assertEquals(List.of("外资", "国企", "民营", "政府机关", "事业单位"),
                nature.stream().map(option -> option.get("value")).toList());
    }

    private static Map<String, Object> card(long id, String title, String skills) {
        Map<String, Object> card = new LinkedHashMap<>();
        card.put("id", id);
        card.put("title", title);
        card.put("skills", skills);
        card.put("companyName", "星辰科技");
        card.put("description", "一大段岗位描述");
        return card;
    }

    @Test
    void similarJobsAreRankedBySharedSkillsAndFilledUpToFive() {
        Job job = new Job();
        job.setId(1L);
        job.setCategory("后端开发");
        job.setCity("杭州");
        job.setSkills("Java,Spring Boot,MySQL");
        when(jobMapper.selectById(1L)).thenReturn(job);
        List<Map<String, Object>> same = new ArrayList<>();
        same.add(card(11L, "Java 开发", "Java,Spring Boot,MySQL,Redis"));
        same.add(card(12L, "Go 开发", "Go,Docker"));
        same.add(card(13L, "Python 开发", "Java,Python"));
        when(jobMapper.selectSameCategory(1L, "后端开发", "杭州", 30)).thenReturn(same);

        List<Map<String, Object>> similar = service.similar(1L);

        // 技能重合多的排在前面；同类的只有 3 个，不足 5 个时去最近发布的岗位里补
        assertEquals(List.of(11L, 13L, 12L), similar.stream().map(m -> m.get("id")).toList());
        verify(jobMapper).selectLatestPublished(1L, 9);
        // 卡片只带要显示的字段，岗位描述不跟着走
        assertEquals("Java 开发", similar.get(0).get("title"));
        assertEquals("星辰科技", similar.get(0).get("companyName"));
        assertFalse(similar.get(0).containsKey("description"));
    }

    @Test
    void similarJobsDoNotRepeatTheJobItselfOrEachOther() {
        Job job = new Job();
        job.setId(1L);
        job.setCategory("后端开发");
        when(jobMapper.selectById(1L)).thenReturn(job);
        when(jobMapper.selectSameCategory(1L, "后端开发", null, 30)).thenReturn(new ArrayList<>());
        // 补位的查询里混进了这个岗位自己，以及同一个岗位出现两次
        List<Map<String, Object>> latest = new ArrayList<>();
        latest.add(card(1L, "自己", "Java"));
        latest.add(card(21L, "Java 后端", "Java"));
        latest.add(card(21L, "Java 后端", "Java"));
        latest.add(card(22L, "前端", "Vue"));
        when(jobMapper.selectLatestPublished(1L, 6)).thenReturn(latest);

        List<Map<String, Object>> similar = service.similar(1L);

        assertEquals(List.of(21L, 22L), similar.stream().map(m -> m.get("id")).toList());
    }

    @Test
    void aMissingJobHasNoSimilarJobs() {
        when(jobMapper.selectById(9L)).thenReturn(null);

        assertEquals(404, assertThrows(BusinessException.class, () -> service.similar(9L)).getCode());
    }

    @Test
    void skillsAreSplitOnEverySeparatorAndComparedCaseInsensitively() {
        assertEquals(List.of("java", "spring boot", "mysql"), JobService.skills("Java，Spring Boot; MySQL "));
        assertEquals(List.of("java"), JobService.skills("Java,java,JAVA"));
        assertTrue(JobService.skills("  ").isEmpty());
        assertEquals(2, JobService.overlap(List.of("java", "mysql", "redis"), List.of("MySQL", "go", "JAVA")));
        assertEquals(0, JobService.overlap(List.of("java"), List.of()));
    }

    @Test
    @SuppressWarnings("unchecked")
    void theAiDraftComesFromAgentServiceAndIsNotSaved() {
        Map<String, Object> draft = new LinkedHashMap<>();
        draft.put("highlights", List.of("招聘平台开发"));
        draft.put("aiMeta", Map.of("source", "MODEL"));
        when(agentFeignClient.jobDetail(any())).thenReturn(Result.ok(draft));

        assertSame(draft, service.generateDetail(request("后端开发")));

        ArgumentCaptor<Map<String, Object>> sent = ArgumentCaptor.forClass(Map.class);
        verify(agentFeignClient).jobDetail(sent.capture());
        @SuppressWarnings("unchecked")
        Map<String, Object> job = (Map<String, Object>) sent.getValue().get("job");
        assertEquals("Java后端开发工程师", job.get("title"));
        assertEquals("负责后端服务的设计与开发", job.get("description"));
        // 草稿只是草稿：整理一次不会写库
        verify(jobMapper, never()).insert(any(Job.class));
        verify(jobMapper, never()).updateById(any(Job.class));
    }

    @Test
    void theAiDraftNeedsTheJobContentAndFailsClearlyWhenAgentServiceIsDown() {
        assertThrows(BusinessException.class, () -> service.generateDetail(new JobRequest(" ", null, null, null, null,
                null, null, null, null, null, "  ", "", null, null, null, null, null, null)));

        when(agentFeignClient.jobDetail(any())).thenReturn(null);
        BusinessException down = assertThrows(BusinessException.class, () -> service.generateDetail(request("后端开发")));
        assertEquals(500, down.getCode());
    }

    @Test
    void hrListsAndGetSavedJobsComeWithParsedLists() {
        Job stored = new Job();
        stored.setId(7L);
        stored.setTitle("Java后端开发工程师");
        stored.setHighlightsJson("[\"招聘平台开发\"]");
        stored.setKeywordsJson(null);
        stored.setResponsibilitiesJson("坏了的 JSON");
        Page<Job> page = new Page<>(1, 10);
        page.setRecords(new ArrayList<>(List.of(stored)));
        when(jobMapper.selectPage(any(), any())).thenReturn(page);

        Job listed = service.hrPage(null, null, 1, 10).getRecords().get(0);

        assertEquals(List.of("招聘平台开发"), listed.getHighlights());
        assertEquals(List.of(), listed.getKeywords());
        assertEquals(List.of(), listed.getResponsibilities());
        assertNull(listed.getHighlightsJson(), "原始的 JSON 字符串不再返回");
        assertNull(listed.getKeywordsJson());
        assertNull(listed.getResponsibilitiesJson());
    }
}
