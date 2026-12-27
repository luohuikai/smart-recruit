package com.recruit.biz.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.biz.entity.Interview;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

public interface InterviewMapper extends BaseMapper<Interview> {

    @Select("SELECT i.*, j.title AS jobTitle, c.name AS companyName, u.nickname AS hrName " +
            "FROM interview i LEFT JOIN job j ON i.job_id = j.id LEFT JOIN company c ON j.company_id = c.id " +
            "LEFT JOIN sys_user u ON i.hr_user_id = u.id " +
            "WHERE i.seeker_id = #{seekerId} ORDER BY i.interview_time DESC")
    List<Map<String, Object>> selectSeekerList(@Param("seekerId") Long seekerId);

    @Select("SELECT i.*, j.title AS jobTitle, u.nickname AS seekerName, sp.real_name AS realName, " +
            "sp.education AS education, sp.skills AS seekerSkills " +
            "FROM interview i LEFT JOIN job j ON i.job_id = j.id LEFT JOIN sys_user u ON i.seeker_id = u.id " +
            "LEFT JOIN seeker_profile sp ON sp.user_id = i.seeker_id " +
            "WHERE i.hr_user_id = #{hrUserId} ORDER BY i.interview_time DESC")
    List<Map<String, Object>> selectHrList(@Param("hrUserId") Long hrUserId);

    /** 平台全部面试（管理员监管），只取列表要显示的列 */
    @Select("<script>" +
            "SELECT i.id, i.status, i.type, i.location, i.interview_time AS interviewTime, " +
            "j.title AS jobTitle, c.name AS companyName, u.nickname AS seekerName, sp.real_name AS realName, " +
            "h.nickname AS hrName " +
            "FROM interview i LEFT JOIN job j ON i.job_id = j.id LEFT JOIN company c ON j.company_id = c.id " +
            "LEFT JOIN sys_user u ON i.seeker_id = u.id LEFT JOIN seeker_profile sp ON sp.user_id = i.seeker_id " +
            "LEFT JOIN sys_user h ON i.hr_user_id = h.id " +
            "WHERE 1 = 1 " +
            "<if test='keyword != null and keyword != \"\"'>" +
            "  AND (j.title LIKE CONCAT('%', #{keyword}, '%') OR c.name LIKE CONCAT('%', #{keyword}, '%') " +
            "  OR u.nickname LIKE CONCAT('%', #{keyword}, '%') OR sp.real_name LIKE CONCAT('%', #{keyword}, '%') " +
            "  OR h.nickname LIKE CONCAT('%', #{keyword}, '%')) " +
            "</if>" +
            "<if test='status != null and status != \"\"'> AND i.status = #{status} </if>" +
            "ORDER BY i.interview_time DESC, i.id DESC" +
            "</script>")
    IPage<Map<String, Object>> selectAdminPage(Page<Map<String, Object>> page,
                                               @Param("keyword") String keyword,
                                               @Param("status") String status);

    @Select("SELECT i.*, j.title AS jobTitle, j.description AS jobDescription, j.requirements AS jobRequirements, " +
            "j.skills AS jobSkills, c.name AS companyName, u.nickname AS seekerName, u.phone AS seekerPhone, " +
            "u.email AS seekerEmail, sp.real_name AS realName, sp.education AS education, sp.school AS school, " +
            "sp.skills AS seekerSkills, sp.self_intro AS selfIntro, r.raw_text AS rawText " +
            "FROM interview i LEFT JOIN job j ON i.job_id = j.id LEFT JOIN company c ON j.company_id = c.id " +
            "LEFT JOIN sys_user u ON i.seeker_id = u.id LEFT JOIN seeker_profile sp ON sp.user_id = i.seeker_id " +
            "LEFT JOIN application a ON i.application_id = a.id LEFT JOIN resume r ON a.resume_id = r.id " +
            "WHERE i.id = #{id}")
    Map<String, Object> selectDetailById(@Param("id") Long id);
}
