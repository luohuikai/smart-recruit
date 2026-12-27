package com.recruit.biz.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Map;

/**
 * 看板的数字。原来看板上有几个数字就查几次（HR 看板 13 条、管理员看板 13 条），
 * 现在把同一块面板上的计数写在一条语句里，用标量子查询各数各的，一次取回。
 */
public interface StatsMapper {

    /** HR 招聘看板的十个数字：岗位（总数 / 在招 / 已下架 / 草稿）、投递（总数 / 发出 offer）、面试（总数 / 已完成 / 已预约）、人才库 */
    @Select("SELECT " +
            "(SELECT COUNT(*) FROM job WHERE hr_user_id = #{hrUserId}) AS totalJobs, " +
            "(SELECT COUNT(*) FROM job WHERE hr_user_id = #{hrUserId} AND status = 'PUBLISHED') AS publishedJobs, " +
            "(SELECT COUNT(*) FROM job WHERE hr_user_id = #{hrUserId} AND status = 'CLOSED') AS closedJobs, " +
            "(SELECT COUNT(*) FROM job WHERE hr_user_id = #{hrUserId} AND status = 'DRAFT') AS draftJobs, " +
            "(SELECT COUNT(*) FROM application WHERE hr_user_id = #{hrUserId}) AS totalApplications, " +
            "(SELECT COUNT(*) FROM application WHERE hr_user_id = #{hrUserId} AND status = 'OFFER') AS offerCount, " +
            "(SELECT COUNT(*) FROM interview WHERE hr_user_id = #{hrUserId}) AS totalInterviews, " +
            "(SELECT COUNT(*) FROM interview WHERE hr_user_id = #{hrUserId} AND status = 'COMPLETED') AS completedInterviews, " +
            "(SELECT COUNT(*) FROM interview WHERE hr_user_id = #{hrUserId} AND status = 'SCHEDULED') AS scheduledInterviews, " +
            "(SELECT COUNT(*) FROM talent_pool WHERE hr_user_id = #{hrUserId}) AS talentCount")
    Map<String, Object> hrHeadline(@Param("hrUserId") Long hrUserId);

    /** 管理员看板的十一个数字：用户（总数 / 求职者 / HR / 管理员 / 启用）、企业、岗位（总数 / 在招）、投递、面试、人才库 */
    @Select("SELECT " +
            "(SELECT COUNT(*) FROM sys_user) AS totalUsers, " +
            "(SELECT COUNT(*) FROM sys_user WHERE role = 'SEEKER') AS seekerCount, " +
            "(SELECT COUNT(*) FROM sys_user WHERE role = 'HR') AS hrCount, " +
            "(SELECT COUNT(*) FROM sys_user WHERE role = 'ADMIN') AS adminCount, " +
            "(SELECT COUNT(*) FROM sys_user WHERE status = 1) AS activeUsers, " +
            "(SELECT COUNT(*) FROM company) AS companyCount, " +
            "(SELECT COUNT(*) FROM job) AS totalJobs, " +
            "(SELECT COUNT(*) FROM job WHERE status = 'PUBLISHED') AS publishedJobs, " +
            "(SELECT COUNT(*) FROM application) AS totalApplications, " +
            "(SELECT COUNT(*) FROM interview) AS totalInterviews, " +
            "(SELECT COUNT(*) FROM talent_pool) AS totalTalents")
    Map<String, Object> adminHeadline();
}
