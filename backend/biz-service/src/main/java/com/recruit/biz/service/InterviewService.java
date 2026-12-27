package com.recruit.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.recruit.biz.dto.InterviewRequest;
import com.recruit.biz.entity.Application;
import com.recruit.biz.entity.Interview;
import com.recruit.biz.entity.Job;
import com.recruit.biz.mapper.ApplicationMapper;
import com.recruit.biz.mapper.InterviewMapper;
import com.recruit.biz.mapper.JobMapper;
import com.recruit.biz.statemachine.ApplicationStatus;
import com.recruit.biz.statemachine.InterviewStatus;
import com.recruit.biz.util.CamelMapUtil;
import com.recruit.common.auth.UserContext;
import com.recruit.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 面试预约服务
 */
@Service
@RequiredArgsConstructor
public class InterviewService {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final InterviewMapper interviewMapper;
    private final ApplicationMapper applicationMapper;
    private final JobMapper jobMapper;
    private final NotificationService notificationService;

    /** HR 预约面试（预约成功后投递状态更新为"面试中"） */
    @Transactional(rollbackFor = Exception.class)
    public Interview create(InterviewRequest req) {
        Application application = applicationMapper.selectById(req.applicationId());
        if (application == null) {
            throw new BusinessException(404, "投递记录不存在");
        }
        if (!application.getHrUserId().equals(UserContext.userId())) {
            throw new BusinessException(403, "无权操作该投递记录");
        }
        if (ApplicationStatus.of(application.getStatus()).isFinished()) {
            throw new BusinessException(400, "当前投递状态无法预约面试");
        }
        if (!req.interviewTime().isAfter(LocalDateTime.now())) {
            throw new BusinessException(400, "面试时间必须晚于当前时间");
        }
        Long scheduled = interviewMapper.selectCount(new LambdaQueryWrapper<Interview>()
                .eq(Interview::getApplicationId, application.getId())
                .eq(Interview::getStatus, "SCHEDULED"));
        if (scheduled > 0) {
            throw new BusinessException(400, "该候选人已有待进行的面试，请先完成或取消后再预约");
        }

        Interview interview = new Interview();
        interview.setApplicationId(application.getId());
        interview.setJobId(application.getJobId());
        interview.setSeekerId(application.getSeekerId());
        interview.setHrUserId(UserContext.userId());
        interview.setInterviewTime(req.interviewTime());
        interview.setType("OFFLINE".equalsIgnoreCase(req.type()) ? "OFFLINE" : "ONLINE");
        interview.setLocation(req.location());
        interview.setStatus("SCHEDULED");
        interview.setRemark(req.remark());
        interviewMapper.insert(interview);

        // 投递状态更新为"面试中"
        application.setStatus("INTERVIEWING");
        applicationMapper.updateById(application);

        Job job = jobMapper.selectById(application.getJobId());
        String typeText = "OFFLINE".equals(interview.getType()) ? "线下面试" : "线上面试";
        String locationText = StringUtils.hasText(req.location()) ? "，地点/链接：" + req.location() : "";
        notificationService.send(application.getSeekerId(), "面试邀请",
                "您投递的岗位「" + (job == null ? "" : job.getTitle()) + "」已安排" + typeText
                        + "，时间：" + req.interviewTime().format(TIME_FMT) + locationText + "，请准时参加。",
                "INTERVIEW");
        return interviewMapper.selectById(interview.getId());
    }

    /** 求职者查看自己的面试 */
    public List<Map<String, Object>> myList() {
        return CamelMapUtil.camelList(interviewMapper.selectSeekerList(UserContext.userId()));
    }

    /** HR 查看自己安排的面试 */
    public List<Map<String, Object>> hrList() {
        return CamelMapUtil.camelList(interviewMapper.selectHrList(UserContext.userId()));
    }

    /** 面试详情 */
    public Map<String, Object> detail(Long id) {
        Map<String, Object> detail = interviewMapper.selectDetailById(id);
        if (detail == null) {
            throw new BusinessException(404, "面试记录不存在");
        }
        Map<String, Object> camel = CamelMapUtil.camel(detail);
        String role = UserContext.role();
        Long userId = UserContext.userId();
        boolean allowed = "ADMIN".equals(role)
                || ("SEEKER".equals(role) && userId.equals(toLong(camel.get("seekerId"))))
                || ("HR".equals(role) && userId.equals(toLong(camel.get("hrUserId"))));
        if (!allowed) {
            throw new BusinessException(403, "无权查看该面试");
        }
        return camel;
    }

    /** 更新面试状态（HR 可标记完成/取消，求职者可取消） */
    @Transactional(rollbackFor = Exception.class)
    public void updateStatus(Long id, String status) {
        InterviewStatus target = InterviewStatus.of(status);
        Interview interview = interviewMapper.selectById(id);
        if (interview == null) {
            throw new BusinessException(404, "面试记录不存在");
        }
        String role = UserContext.role();
        Long userId = UserContext.userId();
        boolean isHr = "HR".equals(role) && userId.equals(interview.getHrUserId());
        boolean isSeeker = "SEEKER".equals(role) && userId.equals(interview.getSeekerId());
        boolean isAdmin = "ADMIN".equals(role);
        if (!isHr && !isSeeker && !isAdmin) {
            throw new BusinessException(403, "无权操作该面试");
        }
        if (isSeeker && !"CANCELLED".equals(status)) {
            throw new BusinessException(403, "求职者只能取消面试");
        }
        // 已完成 / 已取消的面试是终态，不能再改，避免"已完成的面试被取消"导致投递状态被错误回退
        if (!InterviewStatus.of(interview.getStatus()).canFinish()) {
            throw new BusinessException(400, "面试已结束，无法再次操作");
        }
        interview.setStatus(target.name());
        interviewMapper.updateById(interview);

        Job job = jobMapper.selectById(interview.getJobId());
        String jobTitle = job == null ? "" : job.getTitle();
        if (target == InterviewStatus.CANCELLED) {
            if (isSeeker) {
                notificationService.send(interview.getHrUserId(), "候选人取消面试",
                        "候选人取消了岗位「" + jobTitle + "」的面试。", "INTERVIEW");
            } else {
                notificationService.send(interview.getSeekerId(), "面试已取消",
                        "岗位「" + jobTitle + "」的面试已取消，请留意后续通知。", "INTERVIEW");
            }
            // 回退投递状态为"已查看"
            Application application = applicationMapper.selectById(interview.getApplicationId());
            if (application != null && "INTERVIEWING".equals(application.getStatus())) {
                application.setStatus("VIEWED");
                applicationMapper.updateById(application);
            }
        } else {
            notificationService.send(interview.getSeekerId(), "面试已完成",
                    "岗位「" + jobTitle + "」的面试已结束，感谢您的参加，请等待后续通知。", "INTERVIEW");
        }
    }

    /**
     * 投递结束（被拒 / 撤回）时，自动取消该投递下所有待进行的面试，并通知对方。
     * 在调用方的事务内执行；不回退投递状态，因为投递本身已经进入终态。
     *
     * @param reason 通知正文的前半句，例如"候选人 X 撤回了对岗位「T」的投递。"
     * @return 被取消的面试数量
     */
    public int cancelScheduledOfApplication(Long applicationId, Long notifyUserId, String reason) {
        List<Interview> scheduled = interviewMapper.selectList(new LambdaQueryWrapper<Interview>()
                .eq(Interview::getApplicationId, applicationId)
                .eq(Interview::getStatus, "SCHEDULED"));
        for (Interview interview : scheduled) {
            interview.setStatus("CANCELLED");
            interviewMapper.updateById(interview);
        }
        if (scheduled.isEmpty()) {
            return 0;
        }
        String times = scheduled.stream()
                .map(i -> i.getInterviewTime().format(TIME_FMT))
                .collect(Collectors.joining("、"));
        notificationService.send(notifyUserId, "面试已取消",
                reason + "原定 " + times + " 的面试已自动取消。", "INTERVIEW");
        return scheduled.size();
    }

    private Long toLong(Object value) {
        return value instanceof Number n ? n.longValue() : null;
    }
}
