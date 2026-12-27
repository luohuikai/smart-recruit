package com.recruit.biz.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.biz.entity.TalentPool;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Map;

public interface TalentPoolMapper extends BaseMapper<TalentPool> {

    @Select("<script>" +
            "SELECT t.*, u.nickname AS seekerName, u.phone AS seekerPhone, u.email AS seekerEmail, " +
            "sp.real_name AS realName, sp.education AS education, sp.school AS school, sp.major AS major, " +
            "sp.city AS city, sp.work_years AS workYears, sp.skills AS seekerSkills, sp.self_intro AS selfIntro, " +
            "r.parsed_json AS parsedJson " +
            "FROM talent_pool t LEFT JOIN sys_user u ON t.seeker_id = u.id " +
            "LEFT JOIN seeker_profile sp ON sp.user_id = t.seeker_id " +
            "LEFT JOIN resume r ON r.id = t.resume_id " +
            "WHERE t.hr_user_id = #{hrUserId} " +
            "<if test='keyword != null and keyword != \"\"'>" +
            "  AND (u.nickname LIKE CONCAT('%', #{keyword}, '%') OR sp.real_name LIKE CONCAT('%', #{keyword}, '%') " +
            "  OR sp.skills LIKE CONCAT('%', #{keyword}, '%') OR t.tags LIKE CONCAT('%', #{keyword}, '%')) " +
            "</if>" +
            "ORDER BY t.created_at DESC" +
            "</script>")
    IPage<Map<String, Object>> selectPoolPage(Page<Map<String, Object>> page,
                                              @Param("hrUserId") Long hrUserId,
                                              @Param("keyword") String keyword);

    /** 平台全部人才库记录（管理员监管）：哪位候选人被哪家企业的哪位 HR 收藏 */
    @Select("<script>" +
            "SELECT t.id, t.tags, t.note, t.created_at AS createdAt, u.nickname AS seekerName, " +
            "sp.real_name AS realName, sp.education AS education, sp.school AS school, sp.skills AS seekerSkills, " +
            "h.nickname AS hrName, " +
            "(SELECT c.name FROM company c WHERE c.hr_user_id = t.hr_user_id ORDER BY c.id LIMIT 1) AS companyName " +
            "FROM talent_pool t LEFT JOIN sys_user u ON t.seeker_id = u.id " +
            "LEFT JOIN seeker_profile sp ON sp.user_id = t.seeker_id LEFT JOIN sys_user h ON t.hr_user_id = h.id " +
            "WHERE 1 = 1 " +
            "<if test='keyword != null and keyword != \"\"'>" +
            "  AND (u.nickname LIKE CONCAT('%', #{keyword}, '%') OR sp.real_name LIKE CONCAT('%', #{keyword}, '%') " +
            "  OR sp.skills LIKE CONCAT('%', #{keyword}, '%') OR t.tags LIKE CONCAT('%', #{keyword}, '%') " +
            "  OR h.nickname LIKE CONCAT('%', #{keyword}, '%')) " +
            "</if>" +
            "ORDER BY t.created_at DESC" +
            "</script>")
    IPage<Map<String, Object>> selectAdminPage(Page<Map<String, Object>> page,
                                               @Param("keyword") String keyword);

    @Select("SELECT t.*, u.nickname AS seekerName, sp.real_name AS realName, sp.education AS education, " +
            "sp.school AS school, sp.major AS major, sp.skills AS seekerSkills, sp.self_intro AS selfIntro, " +
            "r.raw_text AS rawText, r.parsed_json AS parsedJson " +
            "FROM talent_pool t LEFT JOIN sys_user u ON t.seeker_id = u.id " +
            "LEFT JOIN seeker_profile sp ON sp.user_id = t.seeker_id " +
            "LEFT JOIN resume r ON r.id = t.resume_id " +
            "WHERE t.id = #{id}")
    Map<String, Object> selectDetailById(@Param("id") Long id);
}
