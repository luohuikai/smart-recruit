package com.recruit.biz.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.recruit.biz.dto.ApplyRequest;
import com.recruit.biz.entity.Application;
import com.recruit.biz.entity.Job;
import com.recruit.biz.entity.Resume;
import com.recruit.biz.feign.AgentFeignClient;
import com.recruit.biz.mapper.ApplicationMapper;
import com.recruit.biz.mapper.JobMapper;
import com.recruit.biz.mapper.ResumeMapper;
import com.recruit.biz.mapper.SeekerProfileMapper;
import com.recruit.biz.mapper.SysUserMapper;
import com.recruit.common.auth.UserContext;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.result.Result;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 投递与异步算分：投递请求只落库和登记任务，不调用匹配接口；
 * 算分结果回写时认投递轮次、认投递状态、认分数范围。
 *
 * Mapper 用 Mockito 模拟，update(null, wrapper) 里的 set 内容按列名还原后断言
 */
class ApplicationServiceTest {

    private static final String PARAM_MARK = "ew.paramNameValuePairs.";
    private static final Long SEEKER = 10L;

    private final ApplicationMapper applicationMapper = mock(ApplicationMapper.class);
    private final JobMapper jobMapper = mock(JobMapper.class);
    private final ResumeMapper resumeMapper = mock(ResumeMapper.class);
    private final SeekerProfileMapper seekerProfileMapper = mock(SeekerProfileMapper.class);
    private final SysUserMapper sysUserMapper = mock(SysUserMapper.class);
    private final NotificationService notificationService = mock(NotificationService.class);
    private final InterviewService interviewService = mock(InterviewService.class);
    private final AgentFeignClient agentFeignClient = mock(AgentFeignClient.class);
    private final ApplicationService service = new ApplicationService(applicationMapper, jobMapper, resumeMapper,
            seekerProfileMapper, sysUserMapper, notificationService, interviewService, agentFeignClient);

    /** 插入时记下的那条投递，供后面的查询返回 */
    private Application inserted;

    @BeforeAll
    static void initTableInfo() {
        // Lambda wrapper 要靠实体的表信息把方法引用翻译成列名，平时由 MyBatis-Plus 在启动时初始化
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), Application.class);
    }

    @BeforeEach
    void setUp() {
        UserContext.set(new UserContext.LoginUser(SEEKER, "seeker", "SEEKER"));
        Job job = new Job();
        job.setId(1L);
        job.setTitle("Java 后端");
        job.setStatus("PUBLISHED");
        job.setHrUserId(5L);
        job.setSkills("Java,MySQL");
        job.setCity("北京");
        Resume resume = new Resume();
        resume.setId(2L);
        resume.setSeekerId(SEEKER);
        resume.setRawText("熟悉 Java 和 MySQL");
        resume.setParsedJson("{\"name\":\"张三\",\"phone\":\"13800000000\",\"summary\":\"一段简介\","
                + "\"skills\":[\"mysql\",\"Java\"],\"workYears\":3}");
        when(jobMapper.selectById(1L)).thenReturn(job);
        when(resumeMapper.selectById(2L)).thenReturn(resume);
        when(applicationMapper.selectOne(any())).thenReturn(null);
        when(applicationMapper.insert(any(Application.class))).thenAnswer(invocation -> {
            inserted = invocation.getArgument(0);
            inserted.setId(100L);
            return 1;
        });
        when(applicationMapper.selectById(100L)).thenAnswer(invocation -> inserted);
        when(agentFeignClient.enqueueMatchApplication(any())).thenReturn(Result.ok(Map.of("taskId", 1)));
    }

    @AfterEach
    void clearUser() {
        UserContext.clear();
    }

    @SuppressWarnings("unchecked")
    private static LambdaUpdateWrapper<Application> capturedUpdate(ApplicationMapper mapper) {
        ArgumentCaptor<Wrapper<Application>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(mapper).update(isNull(), captor.capture());
        return (LambdaUpdateWrapper<Application>) captor.getValue();
    }

    /** 取出 update wrapper 的 where 条件里的 id */
    private static Long whereId(LambdaUpdateWrapper<?> wrapper) {
        String key = wrapper.getSqlSegment()
                .replaceAll(".*\\bid\\s*=\\s*#\\{ew\\.paramNameValuePairs\\.(\\w+)\\}.*", "$1");
        return (Long) wrapper.getParamNameValuePairs().get(key);
    }

    /** 把 update wrapper 的 set 内容还原成“列名 → 值”，不连数据库就能断言更新了什么 */
    private static Map<String, Object> sets(LambdaUpdateWrapper<?> wrapper) {
        Map<String, Object> params = wrapper.getParamNameValuePairs();
        Map<String, Object> values = new LinkedHashMap<>();
        for (String part : wrapper.getSqlSet().split(",")) {
            // 每一项形如 match_score=#{ew.paramNameValuePairs.MPGENVAL1}
            String column = part.substring(0, part.indexOf('=')).trim();
            String key = part.substring(part.indexOf(PARAM_MARK) + PARAM_MARK.length(), part.lastIndexOf('}'));
            values.put(column, params.get(key));
        }
        return values;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> capturedEnqueueBody() {
        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(agentFeignClient).enqueueMatchApplication(captor.capture());
        return captor.getValue();
    }

    private Application existing(String status) {
        Application existing = new Application();
        existing.setId(100L);
        existing.setJobId(1L);
        existing.setSeekerId(SEEKER);
        existing.setStatus(status);
        existing.setCreatedAt(LocalDateTime.of(2026, 12, 20, 9, 0, 0));
        existing.setMatchScore(80);
        existing.setMatchSummary("上一轮的匹配说明");
        existing.setMatchSource("MODEL");
        when(applicationMapper.selectById(100L)).thenReturn(existing);
        return existing;
    }

    @Test
    void applySavesFirstThenEnqueuesAndNeverWaitsForMatching() {
        Application result = service.apply(new ApplyRequest(1L, 2L, "希望加入"));

        // 投递请求里不再同步调用匹配接口
        verify(agentFeignClient, never()).match(any());
        InOrder order = inOrder(applicationMapper, agentFeignClient);
        order.verify(applicationMapper).insert(any(Application.class));
        order.verify(agentFeignClient).enqueueMatchApplication(any());

        Map<String, Object> body = capturedEnqueueBody();
        assertEquals(100L, body.get("applicationId"));
        assertEquals(SEEKER, body.get("userId"));
        // 传的是结构化档案，不是简历原文。写法原样发出，归一由 agent-service 按技能词典做
        Map<String, Object> profile = (Map<String, Object>) body.get("profile");
        assertEquals(List.of("mysql", "Java"), profile.get("skills"));
        assertEquals(3, profile.get("workYears"));
        assertFalse(body.containsKey("resumeText"));
        assertFalse(body.toString().contains("13800000000"), "算匹配分用不到姓名和联系方式");
        assertFalse(body.toString().contains("张三"));
        assertFalse(body.toString().contains("一段简介"), "简介是自由文本，不发给下游");
        assertEquals("Java 后端", ((Map<String, Object>) body.get("job")).get("title"));
        assertEquals(inserted.getCreatedAt(), body.get("appliedAt"), "回写时靠它认出是哪一轮投递");

        assertNull(result.getMatchScore(), "投递返回时还没有分数");
        assertNull(result.getMatchSource());
        verify(notificationService).send(eq(5L), any(), any(), any());
    }

    @Test
    void resumeWithoutParsedProfileStillAppliesButSkipsMatching() {
        Resume unParsed = new Resume();
        unParsed.setId(2L);
        unParsed.setSeekerId(SEEKER);
        unParsed.setRawText("只有原文，还没解析");
        when(resumeMapper.selectById(2L)).thenReturn(unParsed);

        Application result = service.apply(new ApplyRequest(1L, 2L, null));

        assertEquals("SUBMITTED", result.getStatus());
        assertNull(result.getMatchScore());
        verify(agentFeignClient, never()).enqueueMatchApplication(any());
        verify(notificationService).send(eq(5L), any(), any(), any());
    }

    @Test
    void resumeBelongingToSomeoneElseIsRejected() {
        Resume others = new Resume();
        others.setId(2L);
        others.setSeekerId(999L);
        when(resumeMapper.selectById(2L)).thenReturn(others);

        assertThrows(BusinessException.class, () -> service.apply(new ApplyRequest(1L, 2L, null)));
        verify(agentFeignClient, never()).enqueueMatchApplication(any());
    }

    @Test
    void failingToEnqueueDoesNotFailTheApply() {
        when(agentFeignClient.enqueueMatchApplication(any())).thenThrow(new RuntimeException("agent-service 不可用"));

        Application result = service.apply(new ApplyRequest(1L, 2L, null));

        assertEquals(100L, result.getId());
        assertEquals("SUBMITTED", result.getStatus());
    }

    @Test
    void reapplyClearsThePreviousScoreAndComputesAgain() {
        Application existing = existing("WITHDRAWN");
        when(applicationMapper.selectOne(any())).thenReturn(existing);

        service.apply(new ApplyRequest(1L, 2L, null));

        LambdaUpdateWrapper<Application> clear = capturedUpdate(applicationMapper);
        assertEquals(100L, whereId(clear));
        Map<String, Object> cleared = sets(clear);
        assertEquals(Set.of("match_score", "match_summary", "match_source"), cleared.keySet());
        assertTrue(cleared.values().stream().allMatch(Objects::isNull), "三个字段都应被置空");
        assertEquals(100L, capturedEnqueueBody().get("applicationId"));
    }

    @Test
    void matchResultIsWrittenBackWithItsSource() {
        Application application = existing("SUBMITTED");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("score", 86);
        body.put("summary", "技能匹配 2/2");
        body.put("appliedAt", application.getCreatedAt().toString());
        body.put("aiMeta", Map.of("source", "MODEL", "model", "deepseek-chat"));

        assertTrue(service.applyMatchResult(100L, body));

        LambdaUpdateWrapper<Application> update = capturedUpdate(applicationMapper);
        assertEquals(100L, whereId(update));
        assertEquals(Map.of("match_score", 86, "match_summary", "技能匹配 2/2", "match_source", "MODEL"), sets(update));
    }

    @Test
    void resultFromAnEarlierApplicationIsIgnored() {
        Application application = existing("SUBMITTED");

        assertFalse(service.applyMatchResult(100L, Map.of("score", 90,
                "appliedAt", application.getCreatedAt().minusMinutes(5).toString())));

        verify(applicationMapper, never()).update(any(), any());
    }

    @Test
    void withdrawnOrRejectedApplicationsAreNotUpdated() {
        existing("WITHDRAWN");
        assertFalse(service.applyMatchResult(100L, Map.of("score", 90)));
        existing("REJECTED");
        assertFalse(service.applyMatchResult(100L, Map.of("score", 90)));

        verify(applicationMapper, never()).update(any(), any());
    }

    @Test
    void unknownApplicationIsIgnored() {
        when(applicationMapper.selectById(100L)).thenReturn(null);
        assertFalse(service.applyMatchResult(100L, Map.of("score", 90)));
    }

    @Test
    void scoreOutOfRangeIsRejected() {
        existing("SUBMITTED");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.applyMatchResult(100L, Map.of("score", 120)));
        assertEquals(400, ex.getCode());
        verify(applicationMapper, never()).update(any(), any());
    }

    @Test
    void summaryIsTruncatedAndUnknownSourceIsCleared() {
        existing("SUBMITTED");
        service.applyMatchResult(100L, Map.of("score", 70, "summary", "长".repeat(1500), "aiMeta", Map.of("source", "?")));

        Map<String, Object> sets = sets(capturedUpdate(applicationMapper));
        // match_summary 列长 1000，截到 900 留出余量；必须是硬截，不能像 Spring 的 truncate 那样在末尾追加后缀
        assertEquals("长".repeat(900), sets.get("match_summary"));
        assertNull(sets.get("match_source"));
    }
}
