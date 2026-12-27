package com.recruit.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.biz.dto.TalentAddRequest;
import com.recruit.biz.dto.TalentUpdateRequest;
import com.recruit.biz.entity.Application;
import com.recruit.biz.entity.Resume;
import com.recruit.biz.entity.SysUser;
import com.recruit.biz.entity.TalentPool;
import com.recruit.biz.mapper.ApplicationMapper;
import com.recruit.biz.mapper.ResumeMapper;
import com.recruit.biz.mapper.SysUserMapper;
import com.recruit.biz.mapper.TalentPoolMapper;
import com.recruit.biz.util.CamelMapUtil;
import com.recruit.common.auth.UserContext;
import com.recruit.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 人才库管理服务（HR 收藏候选人，打标签、写备注）。
 *
 * <p>原来这里还有一个“AI 人才分析”：让大模型看着档案写优势、不足、适合岗位，再给一个潜力分。
 * 评估后去掉了（见设计说明 4.2）：优势和不足只是把档案里的技能、年限换个说法，适合的岗位方向技能词典本来就能推出来，
 * 而潜力分没有面试、没有岗位作依据，是个凭空的数字。候选人适不适合某个岗位，看匹配分；面试表现看面试评价。
 */
@Service
@RequiredArgsConstructor
public class TalentPoolService {

    private final TalentPoolMapper talentPoolMapper;
    private final SysUserMapper sysUserMapper;
    private final ApplicationMapper applicationMapper;
    private final ResumeMapper resumeMapper;

    public TalentPool add(TalentAddRequest req) {
        SysUser seeker = sysUserMapper.selectById(req.seekerId());
        if (seeker == null || !"SEEKER".equals(seeker.getRole())) {
            throw new BusinessException(400, "候选人不存在");
        }
        Long hrUserId = UserContext.userId();
        // 人才库是"收藏投递过本企业岗位的候选人"，不能借此读取任意求职者的简历和联系方式
        Long applied = applicationMapper.selectCount(new LambdaQueryWrapper<Application>()
                .eq(Application::getHrUserId, hrUserId).eq(Application::getSeekerId, req.seekerId()));
        if (applied == 0) {
            throw new BusinessException(403, "只能收藏投递过本企业岗位的候选人");
        }
        Long dup = talentPoolMapper.selectCount(new LambdaQueryWrapper<TalentPool>()
                .eq(TalentPool::getHrUserId, hrUserId).eq(TalentPool::getSeekerId, req.seekerId()));
        if (dup > 0) {
            throw new BusinessException(400, "该候选人已在人才库中");
        }
        Long resumeId = req.resumeId();
        if (resumeId != null) {
            Resume resume = resumeMapper.selectById(resumeId);
            if (resume == null || !resume.getSeekerId().equals(req.seekerId())) {
                throw new BusinessException(400, "简历不存在或不属于该候选人");
            }
        } else {
            Resume resume = resumeMapper.selectOne(new LambdaQueryWrapper<Resume>()
                    .eq(Resume::getSeekerId, req.seekerId())
                    .orderByDesc(Resume::getIsDefault).orderByDesc(Resume::getId).last("LIMIT 1"));
            if (resume != null) {
                resumeId = resume.getId();
            }
        }
        TalentPool pool = new TalentPool();
        pool.setHrUserId(hrUserId);
        pool.setSeekerId(req.seekerId());
        pool.setResumeId(resumeId);
        pool.setTags(req.tags());
        pool.setNote(req.note());
        talentPoolMapper.insert(pool);
        return talentPoolMapper.selectById(pool.getId());
    }

    public IPage<Map<String, Object>> page(String keyword, int page, int size) {
        return CamelMapUtil.camelPage(talentPoolMapper.selectPoolPage(new Page<>(page, size), UserContext.userId(), keyword));
    }

    public void update(Long id, TalentUpdateRequest req) {
        TalentPool pool = getOwn(id);
        pool.setTags(req.tags());
        pool.setNote(req.note());
        talentPoolMapper.updateById(pool);
    }

    public void delete(Long id) {
        getOwn(id);
        talentPoolMapper.deleteById(id);
    }

    private TalentPool getOwn(Long id) {
        TalentPool pool = talentPoolMapper.selectById(id);
        if (pool == null) {
            throw new BusinessException(404, "人才库记录不存在");
        }
        if (!pool.getHrUserId().equals(UserContext.userId())) {
            throw new BusinessException(403, "无权操作该记录");
        }
        return pool;
    }

}
