package com.recruit.biz.controller;

import com.recruit.common.auth.RequireRole;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 角色判断统一写在接口的 @RequireRole 上（由 AuthInterceptor 校验），服务里只保留“是不是本人的数据”这类归属校验。
 * 这里两件事：每个接口都写明了谁能调用（新加接口忘了写会在这里失败）；每个接口的角色和这张表一致（放宽了也会被发现）。
 */
class ControllerRoleDeclarationTest {

    private static final Set<String> ALL = Set.of("SEEKER", "HR", "ADMIN");
    private static final Set<String> SEEKER = Set.of("SEEKER");
    private static final Set<String> HR = Set.of("HR");
    private static final Set<String> ADMIN = Set.of("ADMIN");

    /** InternalController 走服务间凭证（X-Service-Token），没有用户登录态，不属于这里管 */
    private static final List<Class<?>> CONTROLLERS = List.of(AdminController.class, ApplicationController.class,
            AiStatusController.class, AssistantController.class, EvaluationController.class, InterviewChatController.class,
            InterviewController.class, JobController.class, NotificationController.class, QuestionController.class,
            ResumeController.class, StatsController.class, TalentPoolController.class);

    /** 每个接口允许的角色，按“类名#方法名”写 */
    private static final Map<String, Set<String>> EXPECTED = Map.ofEntries(
            // 管理端：整个类只有管理员
            Map.entry("AdminController#jobs", ADMIN), Map.entry("AdminController#updateJobStatus", ADMIN),
            Map.entry("AdminController#companies", ADMIN), Map.entry("AdminController#applications", ADMIN),
            Map.entry("AdminController#interviews", ADMIN), Map.entry("AdminController#talents", ADMIN),
            // 大模型接入状态：三个首页都能看；测试连接会真的调用大模型，只有管理员
            Map.entry("AiStatusController#status", ALL), Map.entry("AiStatusController#test", ADMIN),
            // 智能助手：三种角色都能用，对话只属于本人，能查哪些数据由角色决定（都在服务里判断）
            Map.entry("AssistantController#conversations", ALL), Map.entry("AssistantController#open", ALL),
            Map.entry("AssistantController#create", ALL), Map.entry("AssistantController#messages", ALL),
            Map.entry("AssistantController#send", ALL), Map.entry("AssistantController#streaming", ALL),
            // 投递
            Map.entry("ApplicationController#apply", SEEKER), Map.entry("ApplicationController#myList", SEEKER),
            Map.entry("ApplicationController#hrList", HR), Map.entry("ApplicationController#detail", ALL),
            Map.entry("ApplicationController#agents", ALL), Map.entry("ApplicationController#updateStatus", HR),
            Map.entry("ApplicationController#withdraw", SEEKER),
            // 面试评价：生成只有 HR；查看是负责这场面试的 HR 或管理员（归属在服务里判断）；复核也只有负责的 HR
            Map.entry("EvaluationController#generate", HR), Map.entry("EvaluationController#getByInterview", Set.of("HR", "ADMIN")),
            Map.entry("EvaluationController#review", HR),
            // AI 文字面试：候选人本人操作，记录本人 / 负责的 HR / 管理员可看
            Map.entry("InterviewChatController#start", SEEKER), Map.entry("InterviewChatController#send", SEEKER),
            Map.entry("InterviewChatController#finish", SEEKER), Map.entry("InterviewChatController#complete", SEEKER),
            Map.entry("InterviewChatController#streaming", SEEKER), Map.entry("InterviewChatController#summary", SEEKER),
            Map.entry("InterviewChatController#records", ALL), Map.entry("InterviewChatController#transcript", ALL),
            // 面试预约
            Map.entry("InterviewController#create", HR), Map.entry("InterviewController#myList", SEEKER),
            Map.entry("InterviewController#hrList", HR), Map.entry("InterviewController#detail", ALL),
            Map.entry("InterviewController#updateStatus", ALL),
            // 岗位
            Map.entry("JobController#list", ALL), Map.entry("JobController#filters", ALL),
            Map.entry("JobController#categories", ALL),
            Map.entry("JobController#detail", ALL), Map.entry("JobController#similar", ALL),
            Map.entry("JobController#recommend", SEEKER), Map.entry("JobController#match", SEEKER),
            Map.entry("JobController#myJobs", HR), Map.entry("JobController#create", HR),
            Map.entry("JobController#update", HR), Map.entry("JobController#updateStatus", Set.of("HR", "ADMIN")),
            Map.entry("JobController#generateDetail", HR),
            // 消息通知三端通用
            Map.entry("NotificationController#list", ALL), Map.entry("NotificationController#unreadCount", ALL),
            Map.entry("NotificationController#read", ALL), Map.entry("NotificationController#readAll", ALL),
            // 面试题
            Map.entry("QuestionController#generate", HR), Map.entry("QuestionController#list", ALL),
            // 简历：详情只有本人和收到过这份简历的 HR，管理员也不能按 ID 读简历
            Map.entry("ResumeController#upload", SEEKER), Map.entry("ResumeController#myList", SEEKER),
            Map.entry("ResumeController#detail", Set.of("SEEKER", "HR")), Map.entry("ResumeController#setDefault", SEEKER),
            Map.entry("ResumeController#delete", SEEKER), Map.entry("ResumeController#reparse", SEEKER),
            // 统计看板
            Map.entry("StatsController#hrOverview", HR), Map.entry("StatsController#adminOverview", ADMIN),
            // 人才库：整个类只有 HR
            Map.entry("TalentPoolController#add", HR), Map.entry("TalentPoolController#list", HR),
            Map.entry("TalentPoolController#update", HR), Map.entry("TalentPoolController#delete", HR));

    @Test
    void everyEndpointDeclaresWhoMayCallIt() {
        List<String> missing = new ArrayList<>();
        for (Class<?> controller : CONTROLLERS) {
            for (Method method : controller.getDeclaredMethods()) {
                if (AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class) != null
                        && declaredRoles(controller, method).isEmpty()) {
                    missing.add(controller.getSimpleName() + "#" + method.getName());
                }
            }
        }

        assertTrue(missing.isEmpty(), "这些接口没有用 @RequireRole 写明谁能调用：" + missing);
    }

    @Test
    void declaredRolesMatchTheTable() {
        Map<String, Set<String>> actual = new java.util.TreeMap<>();
        for (Class<?> controller : CONTROLLERS) {
            for (Method method : controller.getDeclaredMethods()) {
                if (AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class) != null) {
                    actual.put(controller.getSimpleName() + "#" + method.getName(), declaredRoles(controller, method));
                }
            }
        }

        assertEquals(new TreeSet<>(EXPECTED.keySet()), actual.keySet(), "接口增减了：同步更新这张“谁能调用”的表");
        EXPECTED.forEach((endpoint, roles) -> assertEquals(roles, actual.get(endpoint), endpoint + " 允许的角色变了"));
    }

    /** 方法上的注解优先，没有再看类上的（和 AuthInterceptor 的取法一致） */
    private static Set<String> declaredRoles(Class<?> controller, Method method) {
        RequireRole annotation = AnnotatedElementUtils.findMergedAnnotation(method, RequireRole.class);
        if (annotation == null) {
            annotation = AnnotatedElementUtils.findMergedAnnotation(controller, RequireRole.class);
        }
        return annotation == null ? Set.of() : Set.of(annotation.value());
    }
}
