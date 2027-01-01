package com.recruit.biz.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.biz.entity.Job;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

public interface JobMapper extends BaseMapper<Job> {

    /**
     * 岗位的投递数，列表和详情里一起带出来：累计（不含已撤回）和近 7 天的。
     * 求职者看岗位时，“最近有多少人在投”比总浏览量更能说明这个岗位是不是真的在招。
     * 列表查询是 script 脚本（SQL 里套着 if 标签，按 XML 解析），这段里不能出现小于号，所以不等于写成 !=
     */
    String APPLICATION_COUNTS =
            "(SELECT COUNT(*) FROM application a WHERE a.job_id = j.id AND a.status != 'WITHDRAWN') AS applicationCount, " +
            "(SELECT COUNT(*) FROM application a WHERE a.job_id = j.id AND a.created_at >= DATE_SUB(NOW(), INTERVAL 7 DAY)) AS recentApplicationCount ";

    /** 列表里带的公司的几项 */
    String COMPANY_BRIEF = "c.name AS companyName, c.nature AS companyNature, ";

    /**
     * 岗位列表的筛选条件：关键字、城市、职位类别，加上筛选面板里的四个条件（学历 / 工作年限 / 薪资 / 公司性质）。
     * 取值和归并方式见 JobFilters。script 脚本按 XML 解析，这段里不能出现小于号：薪资下限按整数的 K 数分档，用 BETWEEN 写
     */
    String PUBLISHED_FILTERS =
            "<if test='keyword != null and keyword != \"\"'>" +
            "  AND (j.title LIKE CONCAT('%', #{keyword}, '%') OR j.skills LIKE CONCAT('%', #{keyword}, '%') OR c.name LIKE CONCAT('%', #{keyword}, '%')) " +
            "</if>" +
            "<if test='city != null and city != \"\"'> AND j.city = #{city} </if>" +
            "<if test='category != null and category != \"\"'> AND j.category = #{category} </if>" +
            "<if test='education != null'> AND j.education_req = #{education} </if>" +
            "<if test='experience == \"fresh\"'> AND (j.experience_req = '应届' OR j.job_type IN ('实习', '兼职')) </if>" +
            "<if test='experience == \"year1\"'> AND j.experience_req IN ('1-3年', '3-5年', '5年以上') </if>" +
            "<if test='experience == \"any\"'> AND j.experience_req = '不限' </if>" +
            "<if test='salary == \"lt10\"'> AND j.salary_min BETWEEN 0 AND 9 </if>" +
            "<if test='salary == \"10-20\"'> AND j.salary_min BETWEEN 10 AND 19 </if>" +
            "<if test='salary == \"20-30\"'> AND j.salary_min BETWEEN 20 AND 29 </if>" +
            "<if test='salary == \"gt30\"'> AND j.salary_min >= 30 </if>" +
            "<if test='nature != null'> AND c.nature = #{nature} </if>";

    @Select("SELECT j.*, c.name AS companyName, c.nature AS companyNature, c.industry AS companyIndustry, c.city AS companyCity, " +
            "c.scale AS companyScale, c.address AS companyAddress, c.website AS companyWebsite, c.description AS companyDescription, " +
            "u.nickname AS hrName, " + APPLICATION_COUNTS +
            "FROM job j LEFT JOIN company c ON j.company_id = c.id LEFT JOIN sys_user u ON j.hr_user_id = u.id " +
            "WHERE j.id = #{id}")
    Map<String, Object> selectDetailById(@Param("id") Long id);

    /** 在招岗位列表；筛选参数的取值在 JobFilters 里校验过 */
    @Select("<script>" +
            "SELECT j.*, " + COMPANY_BRIEF + APPLICATION_COUNTS +
            "FROM job j LEFT JOIN company c ON j.company_id = c.id " +
            "WHERE j.status = 'PUBLISHED' " + PUBLISHED_FILTERS +
            "ORDER BY j.created_at DESC" +
            "</script>")
    IPage<Map<String, Object>> selectPublishedPage(Page<Map<String, Object>> page,
                                                   @Param("keyword") String keyword,
                                                   @Param("city") String city,
                                                   @Param("category") String category,
                                                   @Param("education") String education,
                                                   @Param("experience") String experience,
                                                   @Param("salary") String salary,
                                                   @Param("nature") String nature);

    /**
     * 筛选面板的数量：当前关键字 / 城市 / 类别下，每个筛选选项各自还有多少个在招岗位（四组互不影响）。
     * 列名和 JobFilters 里各选项的 countKey 对应
     */
    @Select("<script>" +
            "SELECT COUNT(*) AS total, " +
            "SUM(j.education_req = '不限') AS eduAny, SUM(j.education_req = '大专') AS eduCollege, " +
            "SUM(j.education_req = '本科') AS eduBachelor, SUM(j.education_req = '硕士') AS eduMaster, " +
            "SUM(j.education_req = '博士') AS eduDoctor, " +
            "SUM(j.experience_req = '应届' OR j.job_type IN ('实习', '兼职')) AS expFresh, " +
            "SUM(j.experience_req IN ('1-3年', '3-5年', '5年以上')) AS expYear1, SUM(j.experience_req = '不限') AS expAny, " +
            "SUM(j.salary_min BETWEEN 0 AND 9) AS salLt10, SUM(j.salary_min BETWEEN 10 AND 19) AS sal10to20, " +
            "SUM(j.salary_min BETWEEN 20 AND 29) AS sal20to30, SUM(j.salary_min >= 30) AS salGt30, " +
            "SUM(c.nature = '外资') AS natForeign, SUM(c.nature = '国企') AS natState, SUM(c.nature = '民营') AS natPrivate, " +
            "SUM(c.nature = '政府机关') AS natGov, SUM(c.nature = '事业单位') AS natPublic " +
            "FROM job j LEFT JOIN company c ON j.company_id = c.id " +
            "WHERE j.status = 'PUBLISHED' " +
            "<if test='keyword != null and keyword != \"\"'>" +
            "  AND (j.title LIKE CONCAT('%', #{keyword}, '%') OR j.skills LIKE CONCAT('%', #{keyword}, '%') OR c.name LIKE CONCAT('%', #{keyword}, '%')) " +
            "</if>" +
            "<if test='city != null and city != \"\"'> AND j.city = #{city} </if>" +
            "<if test='category != null and category != \"\"'> AND j.category = #{category} </if>" +
            "</script>")
    Map<String, Object> selectFilterCounts(@Param("keyword") String keyword,
                                           @Param("city") String city,
                                           @Param("category") String category);

    /** 同类别的其它在招岗位：同城的排前面，再看发布时间；技能重合度在 Java 里算 */
    @Select("SELECT j.*, " + COMPANY_BRIEF + APPLICATION_COUNTS +
            "FROM job j LEFT JOIN company c ON j.company_id = c.id " +
            "WHERE j.status = 'PUBLISHED' AND j.category = #{category} AND j.id != #{id} " +
            "ORDER BY (j.city = #{city}) DESC, j.created_at DESC LIMIT #{limit}")
    List<Map<String, Object>> selectSameCategory(@Param("id") Long id, @Param("category") String category,
                                                 @Param("city") String city, @Param("limit") int limit);

    /** 最近发布的在招岗位，同类岗位不够凑数时用它补 */
    @Select("SELECT j.*, " + COMPANY_BRIEF + APPLICATION_COUNTS +
            "FROM job j LEFT JOIN company c ON j.company_id = c.id " +
            "WHERE j.status = 'PUBLISHED' AND j.id != #{id} ORDER BY j.created_at DESC LIMIT #{limit}")
    List<Map<String, Object>> selectLatestPublished(@Param("id") Long id, @Param("limit") int limit);

    @Select("<script>" +
            "SELECT j.*, c.name AS companyName, u.nickname AS hrName " +
            "FROM job j LEFT JOIN company c ON j.company_id = c.id LEFT JOIN sys_user u ON j.hr_user_id = u.id " +
            "WHERE 1 = 1 " +
            "<if test='keyword != null and keyword != \"\"'>" +
            "  AND (j.title LIKE CONCAT('%', #{keyword}, '%') OR c.name LIKE CONCAT('%', #{keyword}, '%')) " +
            "</if>" +
            "<if test='status != null and status != \"\"'> AND j.status = #{status} </if>" +
            "ORDER BY j.id DESC" +
            "</script>")
    IPage<Map<String, Object>> selectAdminPage(Page<Map<String, Object>> page,
                                               @Param("keyword") String keyword,
                                               @Param("status") String status);
}
