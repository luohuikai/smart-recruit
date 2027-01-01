package com.recruit.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.recruit.biz.entity.Company;
import com.recruit.biz.entity.Job;
import com.recruit.biz.entity.Resume;
import com.recruit.biz.mapper.CompanyMapper;
import com.recruit.biz.mapper.ResumeMapper;
import com.recruit.biz.statemachine.ApplicationStatus;
import com.recruit.biz.util.CandidateProfiles;
import com.recruit.common.category.JobCategories;
import com.recruit.common.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 智能助手可以查的“数据工具”：每个工具是一条预先写好、按角色限定的查询，返回一段给模型看的文字。
 *
 * <p>用户问“我投了哪些岗位”“我收到了多少投递”这类问题时，助手不自己写 SQL 去执行——那样模型可能查到别人的数据，
 * 或者被执行简历、岗位里夹带的指令。它只能从这里的工具里选一个、填上参数，由服务端校验后执行：
 * 求职者只能查自己的投递、面试和简历档案，HR 只能查自己岗位的投递和面试，平台统计只有管理员能查。
 * 模型选不了的角色工具，服务端执行前还会再核对一遍。
 *
 * <p>每个工具最多列出 {@link #MAX_ROWS} 条，每条一句话：够回答问题，也不至于把一大段数据塞进提示词。
 */
@Slf4j
@Component
public class AssistantTools {

    /**
     * 一个数据工具。name 是模型引用它用的名字；label 用在回答和页面上（“查了：我的投递”）；
     * description 和 args 是给模型看的说明；roles 是哪些角色能用；query 执行查询
     */
    record Tool(String name, String label, String description, String args, Set<String> roles,
                BiFunction<Long, Map<String, Object>, String> query) {
    }

    public static final String SEEKER = "SEEKER";
    public static final String HR = "HR";
    public static final String ADMIN = "ADMIN";

    /** 每次最多列出几条记录 */
    private static final int MAX_ROWS = 10;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("MM月dd日 HH:mm");
    private static final Set<String> EVERYONE = Set.of(SEEKER, HR, ADMIN);

    private static final Map<String, String> INTERVIEW_LABELS = Map.of("SCHEDULED", "已预约", "COMPLETED", "已完成", "CANCELLED", "已取消");
    private static final Map<String, String> JOB_LABELS = Map.of("PUBLISHED", "在招", "CLOSED", "已关闭", "DRAFT", "草稿");
    private static final Map<String, String> PROFILE_LABELS = Map.of("education", "学历", "school", "院校", "major", "专业",
            "workYears", "工作年限", "city", "城市", "skills", "技能", "workExperience", "工作经历");
    private static final Map<String, String> GROUP_LABELS = Map.of("education", "学历要求", "experience", "工作年限",
            "salary", "薪资", "nature", "公司性质");
    /** 模型可能用状态的中文名当参数，这里把常见的写法对回代码 */
    private static final Map<String, String> APPLICATION_ALIASES = Map.ofEntries(
            Map.entry("已投递", "SUBMITTED"), Map.entry("待查看", "SUBMITTED"), Map.entry("已查看", "VIEWED"),
            Map.entry("面试中", "INTERVIEWING"), Map.entry("已录用", "OFFER"), Map.entry("录用", "OFFER"),
            Map.entry("不合适", "REJECTED"), Map.entry("已拒绝", "REJECTED"), Map.entry("已撤回", "WITHDRAWN"), Map.entry("撤回", "WITHDRAWN"));
    private static final Map<String, String> JOB_ALIASES = Map.of(
            "在招", "PUBLISHED", "上架", "PUBLISHED", "已关闭", "CLOSED", "下架", "CLOSED", "草稿", "DRAFT");
    private static final Map<String, String> SCOPE_ALIASES = Map.ofEntries(
            Map.entry("即将", "upcoming"), Map.entry("待进行", "upcoming"), Map.entry("没进行", "upcoming"), Map.entry("未来", "upcoming"),
            Map.entry("过去", "past"), Map.entry("已完成", "past"), Map.entry("已结束", "past"),
            Map.entry("全部", "all"), Map.entry("所有", "all"));

    private final ApplicationService applicationService;
    private final InterviewService interviewService;
    private final JobService jobService;
    private final RecommendationService recommendationService;
    private final StatsService statsService;
    private final ResumeMapper resumeMapper;
    private final CompanyMapper companyMapper;
    /** 全部工具，顺序固定：给模型看的清单和这里的顺序一致 */
    private final List<Tool> tools;

    public AssistantTools(ApplicationService applicationService, InterviewService interviewService, JobService jobService,
                          RecommendationService recommendationService, StatsService statsService,
                          ResumeMapper resumeMapper, CompanyMapper companyMapper) {
        this.applicationService = applicationService;
        this.interviewService = interviewService;
        this.jobService = jobService;
        this.recommendationService = recommendationService;
        this.statsService = statsService;
        this.resumeMapper = resumeMapper;
        this.companyMapper = companyMapper;
        // 每个工具都按当前登录用户查（各个 service 里已经限定了归属）
        this.tools = List.of(
                new Tool("my_applications", "我的投递", "我投递过的岗位，以及每个投递的进度和匹配分",
                        "status（可选，只看某个状态：SUBMITTED 已投递 / VIEWED 已查看 / INTERVIEWING 面试中 / OFFER 已录用 / REJECTED 不合适 / WITHDRAWN 已撤回）",
                        Set.of(SEEKER), this::seekerApplications),
                new Tool("my_interviews", "我的面试", "我的面试安排：时间、岗位、形式、地点和状态",
                        "scope（可选：upcoming 还没进行的，默认 / past 已经结束或取消的 / all 全部）",
                        Set.of(SEEKER), this::seekerInterviews),
                new Tool("my_profile", "我的简历档案", "我的简历解析出来的档案：技能、学历、院校、专业、工作年限和经历要点",
                        "无参数", Set.of(SEEKER), this::seekerProfile),
                new Tool("recommend_jobs", "岗位智能推荐", "系统为我推荐的在招岗位（按匹配程度排好序）",
                        "无参数", Set.of(SEEKER), this::recommendedJobs),
                new Tool("search_jobs", "找岗位", "按条件查找平台上的在招岗位",
                        "keyword（可选，岗位名或技能关键字）、city（可选，城市）、category（可选，职位类别）、"
                                + "education（可选：不限 / 大专 / 本科 / 硕士 / 博士）、"
                                + "salary（可选：lt10 表示 10K 以下、10-20、20-30、gt30 表示 30K 以上）、"
                                + "nature（可选：外资 / 国企 / 民营 / 政府机关 / 事业单位）",
                        EVERYONE, this::searchJobs),
                new Tool("job_options", "筛选选项", "岗位列表能按哪些条件筛：有哪些职位类别，学历 / 工作年限 / 薪资 / 公司性质各有多少在招岗位",
                        "无参数", EVERYONE, this::jobOptions),
                new Tool("hr_applications", "收到的投递", "投到我发布的岗位的投递：候选人、投的哪个岗位、状态和匹配分",
                        "status（可选，只看某个状态：SUBMITTED 已投递 / VIEWED 已查看 / INTERVIEWING 面试中 / OFFER 已录用 / REJECTED 不合适）",
                        Set.of(HR), this::hrApplications),
                new Tool("hr_interviews", "我安排的面试", "我发布的岗位的面试安排：候选人、岗位、时间、状态",
                        "scope（可选：upcoming 还没进行的，默认 / past 已经结束或取消的 / all 全部）",
                        Set.of(HR), this::hrInterviews),
                new Tool("hr_jobs", "我发布的岗位", "我发布的岗位：名称、状态、城市、薪资",
                        "status（可选：PUBLISHED 在招 / CLOSED 已关闭 / DRAFT 草稿）",
                        Set.of(HR), this::hrJobs),
                new Tool("hr_stats", "招聘看板", "我的招聘看板：岗位数、收到的投递数、面试数、人才库人数、投递最多的岗位、近 7 天投递趋势",
                        "无参数", Set.of(HR), this::hrStats),
                new Tool("company_profile", "企业资料", "我的企业资料：名称、行业、规模、性质、所在城市、地址、简介",
                        "无参数", Set.of(HR), this::companyProfile),
                new Tool("platform_stats", "平台统计", "平台整体数据：用户数、企业数、岗位数、投递数、面试数、投递状态分布、近 7 天投递趋势",
                        "无参数", Set.of(ADMIN), this::platformStats));
    }

    /** 这个角色能用的工具 */
    public List<Tool> forRole(String role) {
        return tools.stream().filter(tool -> tool.roles().contains(role)).toList();
    }

    /** 给模型看的工具清单：名字、说明和参数 */
    public List<Map<String, Object>> specsFor(String role) {
        return forRole(role).stream().map(tool -> {
            Map<String, Object> spec = new LinkedHashMap<>();
            spec.put("name", tool.name());
            spec.put("description", tool.description());
            spec.put("args", tool.args());
            return spec;
        }).toList();
    }

    /** 这个角色能不能用这个名字的工具（模型选了别的角色的工具时为 false） */
    public boolean supports(String role, String name) {
        return find(role, name) != null;
    }

    /** 工具在页面上显示的名字；不认识的名字原样返回 */
    public String labelOf(String name) {
        return tools.stream().filter(tool -> tool.name().equals(name)).map(Tool::label).findFirst().orElse(name);
    }

    /** 执行工具。这个角色用不了的工具直接拒绝；查询本身出错时返回一句说明，不让整个回答失败 */
    public String run(String role, Long userId, String name, Map<String, Object> args) {
        Tool tool = find(role, name);
        if (tool == null) {
            log.warn("智能助手选了 {} 不能用的工具: {}", role, name);
            throw new BusinessException(400, "不支持的数据查询: " + name);
        }
        try {
            return tool.query().apply(userId, args == null ? Map.of() : args);
        } catch (BusinessException e) {
            return "这项数据暂时查不到：" + e.getMessage();
        }
    }

    private Tool find(String role, String name) {
        if (name == null || role == null) {
            return null;
        }
        return tools.stream()
                .filter(tool -> tool.name().equals(name) && tool.roles().contains(role))
                .findFirst().orElse(null);
    }

    // ---------- 求职者 ----------

    private String seekerApplications(Long userId, Map<String, Object> args) {
        List<Map<String, Object>> all = applicationService.myList();
        String status = applicationStatus(args);
        List<Map<String, Object>> rows = all.stream()
                .filter(row -> status == null || status.equals(text(row.get("status")))).toList();
        StringBuilder out = new StringBuilder("我一共投递了 " + all.size() + " 个岗位");
        if (!all.isEmpty()) {
            out.append("，按状态：").append(countBy(all, "status", AssistantTools::applicationLabel));
        }
        if (status != null) {
            out.append("。只看「").append(applicationLabel(status)).append("」的有 ").append(rows.size()).append(" 条");
        }
        out.append('。');
        return withRows(out, rows, "最近的",
                row -> text(row.get("jobTitle")) + "（" + text(row.get("companyName")) + "）："
                        + applicationLabel(text(row.get("status"))) + "，匹配分 " + score(row.get("matchScore"))
                        + "，" + time(row.get("createdAt")) + "投递");
    }

    private String seekerInterviews(Long userId, Map<String, Object> args) {
        List<Map<String, Object>> all = interviewService.myList();
        String scope = scope(args);
        List<Map<String, Object>> rows = interviews(all, scope);
        StringBuilder out = new StringBuilder(switch (scope) {
            case "all" -> "我共有 " + all.size() + " 场面试";
            case "past" -> "我已经结束或取消的面试有 " + rows.size() + " 场";
            default -> "我还有 " + rows.size() + " 场面试没有进行";
        }).append('。');
        return withRows(out, rows, "upcoming".equals(scope) ? "接下来" : "最近",
                row -> time(row.get("interviewTime")) + "｜" + text(row.get("jobTitle"))
                        + "（" + text(row.get("companyName")) + "）｜" + interviewLabel(text(row.get("status")))
                        + suffix("｜", text(row.get("type"))) + suffix("｜", text(row.get("location"))));
    }

    private String seekerProfile(Long userId, Map<String, Object> args) {
        Resume resume = resumeMapper.selectOne(new LambdaQueryWrapper<Resume>()
                .eq(Resume::getSeekerId, userId).eq(Resume::getIsDefault, 1).last("LIMIT 1"));
        if (resume == null) {
            resume = resumeMapper.selectOne(new LambdaQueryWrapper<Resume>()
                    .eq(Resume::getSeekerId, userId).orderByDesc(Resume::getId).last("LIMIT 1"));
        }
        if (resume == null) {
            return "我还没有上传简历，也就没有档案。可以到「我的简历」上传一份（pdf / docx / txt）。";
        }
        Map<String, Object> profile = CandidateProfiles.of(resume);
        if (profile == null || profile.isEmpty()) {
            return "我的简历「" + resume.getFileName() + "」还没有解析出档案。";
        }
        StringBuilder out = new StringBuilder("我的档案（来自简历「").append(resume.getFileName()).append("」）：");
        for (Map.Entry<String, Object> entry : profile.entrySet()) {
            out.append('\n').append(PROFILE_LABELS.getOrDefault(entry.getKey(), entry.getKey()))
                    .append("：").append(valueText(entry.getValue()));
        }
        return out.toString();
    }

    private String recommendedJobs(Long userId, Map<String, Object> args) {
        Map<String, Object> recommendation;
        try {
            recommendation = recommendationService.recommend(false);
        } catch (BusinessException e) {
            return "现在还没有岗位推荐：" + e.getMessage();
        }
        List<Map<String, Object>> items = maps(recommendation.get("items"));
        if (items.isEmpty()) {
            return "现在没有可推荐的岗位。";
        }
        StringBuilder out = new StringBuilder("为我推荐了 ").append(items.size()).append(" 个岗位");
        if (recommendation.get("recall") instanceof Map<?, ?> recall && recall.get("total") instanceof Number total) {
            out.append("（从 ").append(total).append(" 个在招岗位里选出）");
        }
        out.append('：');
        for (int i = 0; i < items.size(); i++) {
            Map<String, Object> item = items.get(i);
            out.append('\n').append(i + 1).append(". ").append(text(item.get("title"))).append("｜").append(text(item.get("city")))
                    .append("｜").append(salary(item.get("salaryMin"), item.get("salaryMax")))
                    .append("｜推荐分 ").append(item.get("score")).append("｜理由：").append(clip(text(item.get("reason")), 40));
        }
        return out.toString();
    }

    // ---------- 所有角色 ----------

    private String searchJobs(Long userId, Map<String, Object> args) {
        String keyword = arg(args, "keyword");
        String city = arg(args, "city");
        String category = JobCategories.normalize(arg(args, "category"));
        String education = option(args, "education", JobFilters.EDUCATION);
        String salary = option(args, "salary", JobFilters.SALARY);
        String nature = option(args, "nature", JobFilters.NATURE);
        // 参数在前面已经按名单核对过；这里再过一遍 Selection，让它和岗位列表接口用同一套校验
        IPage<Map<String, Object>> page = jobService.publicPage(keyword, city, category,
                JobFilters.Selection.of(education, null, salary, nature), 1, MAX_ROWS);
        String conditions = String.join("、", nonEmpty(keyword, city, category, education, salary, nature));
        StringBuilder out = new StringBuilder(conditions.isEmpty() ? "全部" : "按条件「" + conditions + "」")
                .append("找到 ").append(page.getTotal()).append(" 个在招岗位。");
        return withRows(out, page.getRecords(), "最新发布的",
                row -> text(row.get("title")) + "｜" + text(row.get("companyName")) + "｜" + text(row.get("city"))
                        + "｜" + salary(row.get("salaryMin"), row.get("salaryMax")) + "｜" + text(row.get("educationReq"))
                        + "／" + text(row.get("experienceReq")));
    }

    private String jobOptions(Long userId, Map<String, Object> args) {
        Map<String, Object> panel = jobService.filterPanel(null, null, null);
        StringBuilder out = new StringBuilder("平台在招岗位共 ").append(panel.get("total")).append(" 个。职位类别：")
                .append(String.join("、", JobCategories.ALL)).append('。');
        for (String group : List.of("education", "experience", "salary", "nature")) {
            List<Map<String, Object>> options = maps(panel.get(group));
            if (options.isEmpty()) {
                continue;
            }
            out.append(GROUP_LABELS.get(group)).append('：').append(options.stream()
                    .map(option -> text(option.get("label")) + " " + option.get("count") + " 个").collect(Collectors.joining("、"))).append('。');
        }
        return out.toString();
    }

    // ---------- HR ----------

    private String hrApplications(Long userId, Map<String, Object> args) {
        String status = applicationStatus(args);
        IPage<Map<String, Object>> page = applicationService.hrPage(null, status, 1, MAX_ROWS);
        StringBuilder out = new StringBuilder("我一共收到 ").append(page.getTotal()).append(" 份投递");
        if (status != null) {
            out.append("，其中「").append(applicationLabel(status)).append("」的有 ").append(page.getTotal()).append(" 份");
        }
        out.append('。');
        return withRows(out, page.getRecords(), "最新收到的",
                row -> candidateName(row) + educationSuffix(row)
                        + " → " + text(row.get("jobTitle")) + "：" + applicationLabel(text(row.get("status")))
                        + "，匹配分 " + score(row.get("matchScore")) + "，" + time(row.get("createdAt")) + "投递");
    }

    /** 候选人的学历，写成“（本科）”；没有学历就不写 */
    private static String educationSuffix(Map<String, Object> row) {
        String education = text(row.get("education"));
        return education.isEmpty() ? "" : "（" + education + "）";
    }

    private String hrInterviews(Long userId, Map<String, Object> args) {
        List<Map<String, Object>> all = interviewService.hrList();
        String scope = scope(args);
        List<Map<String, Object>> rows = interviews(all, scope);
        StringBuilder out = new StringBuilder(switch (scope) {
            case "all" -> "我一共安排了 " + all.size() + " 场面试";
            case "past" -> "已经结束或取消的面试有 " + rows.size() + " 场";
            default -> "我还有 " + rows.size() + " 场面试没有进行";
        }).append('。');
        return withRows(out, rows, "upcoming".equals(scope) ? "接下来" : "最近",
                row -> time(row.get("interviewTime")) + "｜" + text(row.get("jobTitle")) + "｜" + candidateName(row)
                        + "｜" + interviewLabel(text(row.get("status"))) + suffix("｜", text(row.get("type"))));
    }

    private String hrJobs(Long userId, Map<String, Object> args) {
        String status = jobStatus(args);
        IPage<Job> page = jobService.hrPage(status, null, 1, MAX_ROWS);
        StringBuilder out = new StringBuilder("我一共发布了 ").append(page.getTotal()).append(" 个岗位");
        if (status != null) {
            out.append("，其中「").append(JOB_LABELS.getOrDefault(status, status)).append("」的有 ").append(page.getTotal()).append(" 个");
        }
        out.append('。');
        return withRows(out, page.getRecords(), "最新发布的", job -> text(job.getTitle()) + "｜"
                + JOB_LABELS.getOrDefault(job.getStatus(), text(job.getStatus())) + "｜" + text(job.getCity())
                + "｜" + salary(job.getSalaryMin(), job.getSalaryMax()) + "｜浏览 " + (job.getViewCount() == null ? 0 : job.getViewCount()) + " 次");
    }

    private String hrStats(Long userId, Map<String, Object> args) {
        Map<String, Object> stats = statsService.hrOverview();
        StringBuilder out = new StringBuilder("我的招聘看板：岗位 ").append(num(stats.get("totalJobs")))
                .append(" 个（在招 ").append(num(stats.get("publishedJobs"))).append("、已关闭 ").append(num(stats.get("closedJobs")))
                .append("、草稿 ").append(num(stats.get("draftJobs"))).append("）；收到投递 ").append(num(stats.get("totalApplications")))
                .append(" 份，其中已录用 ").append(num(stats.get("offerCount"))).append(" 份；面试 ").append(num(stats.get("totalInterviews")))
                .append(" 场（待进行 ").append(num(stats.get("scheduledInterviews"))).append("、已完成 ").append(num(stats.get("completedInterviews")))
                .append("）；人才库 ").append(num(stats.get("talentCount"))).append(" 人。");
        appendDistribution(out, stats.get("applicationStatusDist"), "投递状态分布", "份");
        appendTopJobs(out, stats.get("topJobs"));
        appendTrend(out, stats.get("applicationTrend"), "近 7 天收到的投递");
        return out.toString();
    }

    private String companyProfile(Long userId, Map<String, Object> args) {
        Company company = companyMapper.selectOne(new LambdaQueryWrapper<Company>()
                .eq(Company::getHrUserId, userId).last("LIMIT 1"));
        if (company == null || !hasText(company.getName())) {
            return "我还没有填写企业资料。可以到「企业资料」补全名称、行业、规模和简介。";
        }
        StringBuilder out = new StringBuilder("我的企业资料：").append(company.getName());
        appendField(out, "行业", company.getIndustry());
        appendField(out, "规模", company.getScale());
        appendField(out, "性质", company.getNature());
        appendField(out, "所在城市", company.getCity());
        appendField(out, "地址", company.getAddress());
        appendField(out, "网站", company.getWebsite());
        appendField(out, "简介", company.getDescription());
        return out.toString();
    }

    // ---------- 管理员 ----------

    private String platformStats(Long userId, Map<String, Object> args) {
        Map<String, Object> stats = statsService.adminOverview();
        StringBuilder out = new StringBuilder("平台整体：用户 ").append(num(stats.get("totalUsers"))).append("（求职者 ")
                .append(num(stats.get("seekerCount"))).append("、HR ").append(num(stats.get("hrCount"))).append("、管理员 ")
                .append(num(stats.get("adminCount"))).append("，其中正常使用 ").append(num(stats.get("activeUsers"))).append("）；企业 ")
                .append(num(stats.get("companyCount"))).append(" 家；岗位 ").append(num(stats.get("totalJobs"))).append(" 个（在招 ")
                .append(num(stats.get("publishedJobs"))).append("）；投递 ").append(num(stats.get("totalApplications")))
                .append(" 份；面试 ").append(num(stats.get("totalInterviews"))).append(" 场；人才库收藏 ")
                .append(num(stats.get("totalTalents"))).append(" 条。");
        appendDistribution(out, stats.get("applicationStatusDist"), "投递状态分布", "份");
        appendTrend(out, stats.get("applicationTrend"), "近 7 天的投递");
        return out.toString();
    }

    // ---------- 参数与格式 ----------

    /** 参数里的文字：去掉首尾空白，最长 40 个字（参数只用来筛选，不能借它带进来一大段话） */
    private static String arg(Map<String, Object> args, String key) {
        return clip(text(args.get(key)), 40);
    }

    /** 筛选选项的取值：模型的写法和取值、和页面上的文字对得上都算，对不上的当作没填 */
    private static String option(Map<String, Object> args, String key, List<JobFilters.Option> options) {
        String value = arg(args, key);
        for (JobFilters.Option option : options) {
            if (option.value().equalsIgnoreCase(value) || option.label().replace(" ", "").equals(value.replace(" ", ""))) {
                return option.value();
            }
        }
        return null;
    }

    private static String applicationStatus(Map<String, Object> args) {
        String value = arg(args, "status");
        if (value.isEmpty()) {
            return null;
        }
        String code = APPLICATION_ALIASES.getOrDefault(value, value).toUpperCase(Locale.ROOT);
        for (ApplicationStatus status : ApplicationStatus.values()) {
            if (status.name().equals(code)) {
                return code;
            }
        }
        return null;
    }

    private static String jobStatus(Map<String, Object> args) {
        String value = arg(args, "status");
        if (value.isEmpty()) {
            return null;
        }
        String code = JOB_ALIASES.getOrDefault(value, value).toUpperCase(Locale.ROOT);
        return JOB_LABELS.containsKey(code) ? code : null;
    }

    /** 面试的范围：upcoming（默认）/ past / all */
    private static String scope(Map<String, Object> args) {
        String value = arg(args, "scope").toLowerCase(Locale.ROOT);
        String scope = SCOPE_ALIASES.getOrDefault(value, value);
        return switch (scope) {
            case "past", "all" -> scope;
            default -> "upcoming";
        };
    }

    /** 按范围筛面试：还没进行的是“已预约”的，其余（已完成、已取消）都算过去 */
    private static List<Map<String, Object>> interviews(List<Map<String, Object>> all, String scope) {
        Comparator<Map<String, Object>> byTime = Comparator.comparing(row -> localTime(row.get("interviewTime")),
                Comparator.nullsLast(Comparator.naturalOrder()));
        return all.stream().filter(row -> switch (scope) {
            case "all" -> true;
            case "past" -> !"SCHEDULED".equals(text(row.get("status")));
            default -> "SCHEDULED".equals(text(row.get("status")));
        }) // 还没进行的面试按时间从早到晚看，其余从近到远
                .sorted("upcoming".equals(scope) ? byTime : byTime.reversed())
                .toList();
    }

    private static <T> String withRows(StringBuilder out, List<T> rows, String header, Function<T, String> line) {
        if (rows.isEmpty()) {
            return out.append("\n没有符合条件的记录。").toString();
        }
        int shown = Math.min(rows.size(), MAX_ROWS);
        out.append('\n').append(header).append(' ').append(shown).append(" 条：");
        for (int i = 0; i < shown; i++) {
            out.append('\n').append(i + 1).append(". ").append(line.apply(rows.get(i)));
        }
        if (rows.size() > MAX_ROWS) {
            out.append("\n（其余 ").append(rows.size() - MAX_ROWS).append(" 条没有列出）");
        }
        return out.toString();
    }

    private static void appendField(StringBuilder out, String label, String value) {
        if (hasText(value)) {
            out.append("；").append(label).append("：").append(clip(value.trim(), 120));
        }
    }

    private static void appendDistribution(StringBuilder out, Object raw, String label, String unit) {
        List<Map<String, Object>> rows = maps(raw);
        if (!rows.isEmpty()) {
            out.append(label).append('：').append(rows.stream()
                    .map(row -> applicationLabel(text(row.get("status"))) + " " + row.get("cnt") + " " + unit)
                    .collect(Collectors.joining("、"))).append('。');
        }
    }

    private static void appendTopJobs(StringBuilder out, Object raw) {
        List<Map<String, Object>> rows = maps(raw);
        if (!rows.isEmpty()) {
            out.append("收到投递最多的岗位：").append(rows.stream()
                    .map(row -> text(row.get("title")) + " " + row.get("cnt") + " 份").collect(Collectors.joining("、"))).append('。');
        }
    }

    private static void appendTrend(StringBuilder out, Object raw, String label) {
        List<Map<String, Object>> rows = maps(raw);
        if (!rows.isEmpty()) {
            out.append(label).append("：").append(rows.stream()
                    .map(row -> text(row.get("label")) + " " + row.get("cnt") + " 份").collect(Collectors.joining("、"))).append('。');
        }
    }

    private static String countBy(List<Map<String, Object>> rows, String key, Function<String, String> label) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            String value = text(row.get(key));
            counts.merge(value.isEmpty() ? "未知" : value, 1, Integer::sum);
        }
        return counts.entrySet().stream().map(entry -> label.apply(entry.getKey()) + " " + entry.getValue() + " 条")
                .collect(Collectors.joining("、"));
    }

    private static String candidateName(Map<String, Object> row) {
        String name = text(row.get("realName"));
        return name.isEmpty() ? text(row.get("seekerName")) : name;
    }

    /** 档案里一个字段的值：列表用顿号连起来，工作经历每段是“公司 职位 时间” */
    private static String valueText(Object value) {
        if (value instanceof List<?> list) {
            if (list.isEmpty()) {
                return "无";
            }
            if (list.get(0) instanceof Map<?, ?>) {
                return list.stream().map(item -> nonEmpty(text(((Map<?, ?>) item).get("company")),
                                text(((Map<?, ?>) item).get("position")), text(((Map<?, ?>) item).get("period")))
                                .stream().collect(Collectors.joining(" ")))
                        .collect(Collectors.joining("；"));
            }
            return list.stream().map(String::valueOf).collect(Collectors.joining("、"));
        }
        return String.valueOf(value);
    }

    private static List<String> nonEmpty(String... values) {
        List<String> result = new ArrayList<>();
        for (String value : values) {
            if (value != null && !value.isEmpty()) {
                result.add(value);
            }
        }
        return result;
    }

    private static String salary(Object min, Object max) {
        return min == null ? "薪资面议" : min + "-" + (max == null ? min : max) + "K";
    }

    private static String score(Object value) {
        return value == null ? "还在计算" : String.valueOf(value);
    }

    private static String num(Object value) {
        return value == null ? "0" : String.valueOf(value);
    }

    private static String suffix(String separator, String value) {
        return value.isEmpty() ? "" : separator + value;
    }

    private static String applicationLabel(String status) {
        try {
            return ApplicationStatus.valueOf(status).label();
        } catch (IllegalArgumentException | NullPointerException e) {
            return status.isEmpty() ? "未知状态" : status;
        }
    }

    private static String interviewLabel(String status) {
        return INTERVIEW_LABELS.getOrDefault(status, status.isEmpty() ? "未知状态" : status);
    }

    private static LocalDateTime localTime(Object value) {
        if (value instanceof LocalDateTime time) {
            return time;
        }
        if (value instanceof java.sql.Timestamp time) {
            return time.toLocalDateTime();
        }
        if (value instanceof Date date) {
            return date.toInstant().atZone(ZoneId.systemDefault()).toLocalDateTime();
        }
        return null;
    }

    private static String time(Object value) {
        LocalDateTime time = localTime(value);
        return time == null ? "" : time.format(TIME);
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static String clip(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }

    private static boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> maps(Object value) {
        return value instanceof List ? (List<Map<String, Object>>) value : Collections.emptyList();
    }
}
