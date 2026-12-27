package com.recruit.biz.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.biz.entity.Company;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Map;

public interface CompanyMapper extends BaseMapper<Company> {

    @Select("<script>" +
            "SELECT c.*, u.nickname AS hrName, " +
            "(SELECT COUNT(*) FROM job j WHERE j.company_id = c.id) AS jobCount " +
            "FROM company c LEFT JOIN sys_user u ON c.hr_user_id = u.id " +
            "WHERE 1 = 1 " +
            "<if test='keyword != null and keyword != \"\"'>" +
            "  AND c.name LIKE CONCAT('%', #{keyword}, '%') " +
            "</if>" +
            "ORDER BY c.id DESC" +
            "</script>")
    IPage<Map<String, Object>> selectAdminPage(Page<Map<String, Object>> page, @Param("keyword") String keyword);
}
