package com.recruit.biz.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.biz.entity.Application;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

public interface ApplicationMapper extends BaseMapper<Application> {

    @Select("SELECT a.*, j.title AS jobTitle, j.city AS jobCity, j.salary_min AS salaryMin, j.salary_max AS salaryMax, " +
            "j.job_type AS jobType, c.name AS companyName " +
            "FROM application a LEFT JOIN job j ON a.job_id = j.id LEFT JOIN company c ON j.company_id = c.id " +
            "WHERE a.seeker_id = #{seekerId} ORDER BY a.created_at DESC")
    List<Map<String, Object>> selectSeekerList(@Param("seekerId") Long seekerId);

    @Select("<script>" +
            "SELECT a.*, j.title AS jobTitle, u.nickname AS seekerName, sp.real_name AS realName, " +
            "sp.education AS education, sp.school AS school, sp.skills AS seekerSkills " +
            "FROM application a LEFT JOIN job j ON a.job_id = j.id " +
            "LEFT JOIN sys_user u ON a.seeker_id = u.id LEFT JOIN seeker_profile sp ON sp.user_id = a.seeker_id " +
            "WHERE a.hr_user_id = #{hrUserId} " +
            "<if test='jobId != null'> AND a.job_id = #{jobId} </if>" +
            "<if test='status != null and status != \"\"'> AND a.status = #{status} </if>" +
            "ORDER BY a.created_at DESC" +
            "</script>")
    IPage<Map<String, Object>> selectHrPage(Page<Map<String, Object>> page,
                                            @Param("hrUserId") Long hrUserId,
                                            @Param("jobId") Long jobId,
                                            @Param("status") String status);

    /** 平台全部投递（管理员监管），只取列表要显示的列 */
    @Select("<script>" +
            "SELECT a.id, a.job_id AS jobId, a.seeker_id AS seekerId, a.status, a.match_score AS matchScore, " +
            "a.created_at AS createdAt, j.title AS jobTitle, j.city AS jobCity, c.name AS companyName, " +
            "u.nickname AS seekerName, sp.real_name AS realName " +
            "FROM application a LEFT JOIN job j ON a.job_id = j.id LEFT JOIN company c ON j.company_id = c.id " +
            "LEFT JOIN sys_user u ON a.seeker_id = u.id LEFT JOIN seeker_profile sp ON sp.user_id = a.seeker_id " +
            "WHERE 1 = 1 " +
            "<if test='keyword != null and keyword != \"\"'>" +
            "  AND (j.title LIKE CONCAT('%', #{keyword}, '%') OR c.name LIKE CONCAT('%', #{keyword}, '%') " +
            "  OR u.nickname LIKE CONCAT('%', #{keyword}, '%') OR sp.real_name LIKE CONCAT('%', #{keyword}, '%')) " +
            "</if>" +
            "<if test='status != null and status != \"\"'> AND a.status = #{status} </if>" +
            "ORDER BY a.created_at DESC" +
            "</script>")
    IPage<Map<String, Object>> selectAdminPage(Page<Map<String, Object>> page,
                                               @Param("keyword") String keyword,
                                               @Param("status") String status);

    @Select("SELECT a.*, j.title AS jobTitle, j.city AS jobCity, j.job_type AS jobType, " +
            "j.education_req AS educationReq, j.experience_req AS experienceReq, j.skills AS jobSkills, " +
            "j.description AS jobDescription, j.requirements AS jobRequirements, " +
            "j.salary_min AS salaryMin, j.salary_max AS salaryMax, c.name AS companyName, " +
            "u.nickname AS seekerName, u.phone AS seekerPhone, u.email AS seekerEmail, " +
            "sp.real_name AS realName, sp.gender AS gender, sp.education AS education, sp.school AS school, " +
            "sp.major AS major, sp.city AS seekerCity, sp.work_years AS workYears, " +
            "sp.skills AS seekerSkills, sp.self_intro AS selfIntro, " +
            "r.parsed_json AS parsedJson, r.raw_text AS rawText, r.file_name AS resumeFileName " +
            "FROM application a LEFT JOIN job j ON a.job_id = j.id LEFT JOIN company c ON j.company_id = c.id " +
            "LEFT JOIN sys_user u ON a.seeker_id = u.id LEFT JOIN seeker_profile sp ON sp.user_id = a.seeker_id " +
            "LEFT JOIN resume r ON a.resume_id = r.id WHERE a.id = #{id}")
    Map<String, Object> selectDetailById(@Param("id") Long id);

    @Select("SELECT status, COUNT(*) AS cnt FROM application GROUP BY status")
    List<Map<String, Object>> countByStatus();

    @Select("SELECT status, COUNT(*) AS cnt FROM application WHERE hr_user_id = #{hrUserId} GROUP BY status")
    List<Map<String, Object>> countByStatusForHr(@Param("hrUserId") Long hrUserId);

    @Select("SELECT DATE_FORMAT(created_at, '%m-%d') AS label, COUNT(*) AS cnt FROM application " +
            "WHERE created_at >= DATE_SUB(CURDATE(), INTERVAL 6 DAY) " +
            "GROUP BY DATE_FORMAT(created_at, '%m-%d') ORDER BY label")
    List<Map<String, Object>> countDailyLast7Days();

    @Select("SELECT DATE_FORMAT(created_at, '%m-%d') AS label, COUNT(*) AS cnt FROM application " +
            "WHERE hr_user_id = #{hrUserId} AND created_at >= DATE_SUB(CURDATE(), INTERVAL 6 DAY) " +
            "GROUP BY DATE_FORMAT(created_at, '%m-%d') ORDER BY label")
    List<Map<String, Object>> countDailyLast7DaysForHr(@Param("hrUserId") Long hrUserId);

    @Select("SELECT j.title AS title, COUNT(a.id) AS cnt FROM application a JOIN job j ON a.job_id = j.id " +
            "WHERE a.hr_user_id = #{hrUserId} GROUP BY j.id, j.title ORDER BY cnt DESC LIMIT 5")
    List<Map<String, Object>> topJobsForHr(@Param("hrUserId") Long hrUserId);
}
