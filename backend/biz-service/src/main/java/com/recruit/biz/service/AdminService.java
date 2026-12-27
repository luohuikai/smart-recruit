package com.recruit.biz.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.biz.entity.Job;
import com.recruit.biz.mapper.ApplicationMapper;
import com.recruit.biz.mapper.CompanyMapper;
import com.recruit.biz.mapper.InterviewMapper;
import com.recruit.biz.mapper.JobMapper;
import com.recruit.biz.mapper.TalentPoolMapper;
import com.recruit.biz.statemachine.ApplicationStatus;
import com.recruit.biz.util.CamelMapUtil;
import com.recruit.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Set;

/**
 * 管理员系统监管服务（岗位/企业，以及首页三张统计卡片点进去的投递、面试、人才库列表）
 */
@Service
@RequiredArgsConstructor
public class AdminService {

    private static final Set<String> JOB_STATUS = Set.of("DRAFT", "PUBLISHED", "CLOSED");
    private static final Set<String> INTERVIEW_STATUS = Set.of("SCHEDULED", "COMPLETED", "CANCELLED");

    private final JobMapper jobMapper;
    private final CompanyMapper companyMapper;
    private final ApplicationMapper applicationMapper;
    private final InterviewMapper interviewMapper;
    private final TalentPoolMapper talentPoolMapper;

    public IPage<Map<String, Object>> jobPage(String keyword, String status, int page, int size) {
        return CamelMapUtil.camelPage(jobMapper.selectAdminPage(new Page<>(page, size), keyword, status));
    }

    public void updateJobStatus(Long id, String status) {
        if (!JOB_STATUS.contains(status)) {
            throw new BusinessException(400, "非法的岗位状态");
        }
        Job job = jobMapper.selectById(id);
        if (job == null) {
            throw new BusinessException(404, "岗位不存在");
        }
        job.setStatus(status);
        jobMapper.updateById(job);
    }

    public IPage<Map<String, Object>> companyPage(String keyword, int page, int size) {
        return CamelMapUtil.camelPage(companyMapper.selectAdminPage(new Page<>(page, size), keyword));
    }

    /** 平台全部投递（含已撤回），可按岗位/企业/候选人搜索、按状态筛选 */
    public IPage<Map<String, Object>> applicationPage(String keyword, String status, int page, int size) {
        if (status != null && !status.isBlank()) {
            // 不在状态机里的值直接 400，不拿去拼查询
            ApplicationStatus.of(status);
        }
        return CamelMapUtil.camelPage(applicationMapper.selectAdminPage(new Page<>(page, size), keyword, status));
    }

    /** 平台全部面试 */
    public IPage<Map<String, Object>> interviewPage(String keyword, String status, int page, int size) {
        if (status != null && !status.isBlank() && !INTERVIEW_STATUS.contains(status)) {
            throw new BusinessException(400, "非法的面试状态: " + status);
        }
        return CamelMapUtil.camelPage(interviewMapper.selectAdminPage(new Page<>(page, size), keyword, status));
    }

    /** 平台全部人才库记录 */
    public IPage<Map<String, Object>> talentPage(String keyword, int page, int size) {
        return CamelMapUtil.camelPage(talentPoolMapper.selectAdminPage(new Page<>(page, size), keyword));
    }
}
