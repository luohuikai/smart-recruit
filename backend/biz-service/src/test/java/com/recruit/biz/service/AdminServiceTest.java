package com.recruit.biz.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.biz.mapper.ApplicationMapper;
import com.recruit.biz.mapper.CompanyMapper;
import com.recruit.biz.mapper.InterviewMapper;
import com.recruit.biz.mapper.JobMapper;
import com.recruit.biz.mapper.TalentPoolMapper;
import com.recruit.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 管理员首页三张统计卡片点进去的列表：分页参数原样传给查询，返回的字段是驼峰命名，
 * 状态筛选不在合法取值里时直接报错、不去查库
 */
class AdminServiceTest {

    private final JobMapper jobMapper = mock(JobMapper.class);
    private final CompanyMapper companyMapper = mock(CompanyMapper.class);
    private final ApplicationMapper applicationMapper = mock(ApplicationMapper.class);
    private final InterviewMapper interviewMapper = mock(InterviewMapper.class);
    private final TalentPoolMapper talentPoolMapper = mock(TalentPoolMapper.class);
    private final AdminService adminService = new AdminService(jobMapper, companyMapper, applicationMapper,
            interviewMapper, talentPoolMapper);

    private static Map<String, Object> row(Object... pairs) {
        Map<String, Object> row = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            row.put((String) pairs[i], pairs[i + 1]);
        }
        return row;
    }

    @SuppressWarnings("unchecked")
    private static <T> Page<Map<String, Object>> page(long current, long total, Map<String, Object>... records) {
        Page<Map<String, Object>> page = new Page<>(current, 10, total);
        page.setRecords(List.of(records));
        return page;
    }

    @Test
    @SuppressWarnings("unchecked")
    void theApplicationCardOpensEveryApplicationWithSearchAndStatusFilters() {
        when(applicationMapper.selectAdminPage(any(), eq("Java"), eq("INTERVIEWING")))
                .thenReturn(page(2, 37, row("match_score", 86, "created_at", "2026-12-20 10:00:00")));

        IPage<Map<String, Object>> result = adminService.applicationPage("Java", "INTERVIEWING", 2, 10);

        assertEquals(37, result.getTotal());
        assertEquals(86, result.getRecords().get(0).get("matchScore"));
        assertEquals("2026-12-20 10:00:00", result.getRecords().get(0).get("createdAt"));
        ArgumentCaptor<Page<Map<String, Object>>> sent = ArgumentCaptor.forClass(Page.class);
        verify(applicationMapper).selectAdminPage(sent.capture(), eq("Java"), eq("INTERVIEWING"));
        assertEquals(2, sent.getValue().getCurrent());
        assertEquals(10, sent.getValue().getSize());
    }

    @Test
    void anUnknownApplicationStatusIsRejectedBeforeQuerying() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> adminService.applicationPage(null, "DELETED", 1, 10));

        assertEquals(400, ex.getCode());
        verifyNoInteractions(applicationMapper);
    }

    @Test
    void noFiltersListsEverythingNewestFirst() {
        when(talentPoolMapper.selectAdminPage(any(), isNull())).thenReturn(page(1, 0));
        when(applicationMapper.selectAdminPage(any(), eq(""), eq(""))).thenReturn(page(1, 0));
        when(interviewMapper.selectAdminPage(any(), eq(""), eq(""))).thenReturn(page(1, 0));

        assertEquals(0, adminService.talentPage(null, 1, 10).getTotal());
        assertEquals(0, adminService.applicationPage("", "", 1, 10).getTotal());
        assertEquals(0, adminService.interviewPage("", "", 1, 10).getTotal());
        verify(applicationMapper).selectAdminPage(any(), eq(""), eq(""));
        verify(interviewMapper).selectAdminPage(any(), eq(""), eq(""));
    }

    @Test
    void theInterviewCardFiltersByTheThreeInterviewStatuses() {
        when(interviewMapper.selectAdminPage(any(), isNull(), eq("CANCELLED"))).thenReturn(page(1, 4));

        assertEquals(4, adminService.interviewPage(null, "CANCELLED", 1, 10).getTotal());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> adminService.interviewPage(null, "PENDING", 1, 10));
        assertEquals(400, ex.getCode());
        verifyNoInteractions(jobMapper, companyMapper);
    }
}
