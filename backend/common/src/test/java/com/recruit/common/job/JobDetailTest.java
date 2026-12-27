package com.recruit.common.job;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 岗位介绍的四块内容：HR 手填的和模型生成的都过同一套整理；模型生成的还要对照岗位原文
 */
class JobDetailTest {

    /** 对照用的岗位原文：名称、技能、职责、要求；不含城市和薪资（页面上单独显示，也不该成为关键词） */
    private static final String PROSE = "负责公司招聘 SaaS 平台后端服务的设计与开发；参与微服务架构搭建与优化 "
            + "1. 本科及以上学历，1-3年Java开发经验；2. 熟练掌握 Spring Boot、MySQL、Redis";
    private static final String SOURCE = "Java后端开发工程师 后端开发 Java,Spring Boot,MySQL,Redis,微服务 " + PROSE;

    @Test
    void handWrittenItemsAreCleanedCappedAndDeduplicated() {
        JobDetail.Detail detail = JobDetail.normalize(
                List.of(" 1. 招聘平台后端开发；", "• 微服务架构搭建。", "招聘平台后端开发", " ", "spring boot", "Spring  Boot", " five ", "six", "seven"),
                "[\"Java\", \"MySQL\", \"Redis\", \"java\"]",
                List.of("你应有 1-3 年 Java 开发经验。", "熟悉 MySQL。"),
                "负责后端服务的设计与开发\n- 参与架构搭建\n（3）编写文档");

        // 去掉序号和句读；忽略大小写和空白后重复的只留一条；超过 5 条的不要
        assertEquals(List.of("招聘平台后端开发", "微服务架构搭建", "spring boot", "five", "six"), detail.highlights());
        // 关键词可以传 JSON 数组的字符串
        assertEquals(List.of("Java", "MySQL", "Redis"), detail.keywords());
        // 一段话被写成几句的数组时拼回去
        assertEquals("你应有 1-3 年 Java 开发经验。熟悉 MySQL。", detail.lookingFor());
        // 字符串按行拆开
        assertEquals(List.of("负责后端服务的设计与开发", "参与架构搭建", "编写文档"), detail.responsibilities());
    }

    @Test
    void longItemsAreCutAndEmptyInputIsEmpty() {
        JobDetail.Detail detail = JobDetail.normalize(
                List.of("甲".repeat(40)), List.of("乙".repeat(25), "戊".repeat(31)), "丙".repeat(400), List.of("丁".repeat(80)));

        assertEquals(30, detail.highlights().get(0).length());
        // 25 个字符的关键词放得下；31 个字符的超长，整条丢弃而不是截断
        assertEquals(List.of("乙".repeat(25)), detail.keywords());
        assertEquals(300, detail.lookingFor().length());
        assertEquals(60, detail.responsibilities().get(0).length());

        JobDetail.Detail empty = JobDetail.normalize(null, "", "   ", List.of());
        assertTrue(empty.isEmpty());
        // 不足 10 个字的一句不成一段话
        assertTrue(JobDetail.normalize(null, null, "太短", null).isEmpty());
    }

    @Test
    void longEnglishItemsAreCutBetweenWordsAndOverlongKeywordsAreDropped() {
        // 正文是英文的岗位，模型会把英文技术名称原样留下：不能把 “Natural Language Processing” 截成 “Natural Language Pro”
        JobDetail.Detail detail = JobDetail.normalize(
                List.of("Develop recommendation algorithms for feeds", "abcdefghij".repeat(4)),
                List.of("Natural Language Processing", "Business Process Reengineering and Beyond"),
                "abcdefgh ".repeat(34),
                List.of("Collaborate with cross-functional teams"));

        // 切口落在单词里时退到这个单词之前；整条就是一个长单词时只能硬切
        assertEquals(List.of("Develop recommendation", "abcdefghij".repeat(3)), detail.highlights());
        assertEquals(List.of("Natural Language Processing"), detail.keywords());
        assertEquals(("abcdefgh ".repeat(33)).trim(), detail.lookingFor());
        assertEquals(List.of("Collaborate with cross-functional teams"), detail.responsibilities());
        assertEquals("abcdefgh ".repeat(3).trim(), JobDetail.cut("abcdefgh ".repeat(5), 30));
        assertEquals("甲".repeat(12), JobDetail.cut("甲".repeat(20), 12), "中文没有单词边界，照常在长度处切");
    }

    @Test
    void generatedItemsThatAreNotInTheJobTextAreDropped() {
        List<String> highlights = List.of(
                "招聘SaaS平台后端开发",      // 改写自原文
                "弹性办公，下午茶",          // 原文里没有：编出来的福利
                "五险一金，年度旅游");
        JobDetail.Detail detail = JobDetail.grounded(JobDetail.normalize(
                highlights,
                List.of("Spring Boot", "微服务", "Redis", "杭州"),
                "你应有 1-3 年 Java 开发经验，熟悉 Spring Boot 和 MySQL。",
                List.of("参与微服务架构搭建与优化", "负责前台小程序页面的开发")), SOURCE, PROSE);

        // 只剩一条亮点，不够一个板块，整块留空
        assertTrue(detail.highlights().isEmpty(), detail.highlights().toString());
        // 关键词里的城市不在岗位原文里（原文只含名称、技能、职责、要求），被筛掉
        assertEquals(List.of("Spring Boot", "微服务", "Redis"), detail.keywords());
        assertEquals("你应有 1-3 年 Java 开发经验，熟悉 Spring Boot 和 MySQL。", detail.lookingFor());
        // 两条职责只剩一条原文里的，不够一个板块
        assertTrue(detail.responsibilities().isEmpty(), detail.responsibilities().toString());
    }

    @Test
    void groundingIsSkippedWhenTheJobItselfIsNotWrittenInChinese() {
        String english = "CV算法工程师 Computer Vision, Deep Learning, OpenCV, TensorFlow "
                + "Develop computer vision algorithms; Analyze and process images. Master's degree in Computer Science.";
        String englishProse = "Develop computer vision algorithms; Analyze and process images. Master's degree in Computer Science.";
        JobDetail.Detail generated = JobDetail.normalize(
                List.of("计算机视觉算法开发", "图像分析与处理"), List.of("计算机视觉", "深度学习", "图像处理"),
                "你应拥有计算机科学或相关专业硕士学位，对深度学习有良好理解。",
                List.of("开发计算机视觉算法", "分析与处理图像数据"));

        // 正文是英文，模型把内容翻译成了中文，按词对不上是正常的，不能因此丢掉（名称是中文也不算）
        assertEquals(generated, JobDetail.grounded(generated, english, englishProse));
        assertEquals(generated, JobDetail.grounded(generated, "", ""));
    }

    @Test
    void englishTechNamesInTheSkillsDoNotExcuseAFabricatedHighlight() {
        String skills = "Java,Spring Boot,Spring Cloud,MySQL,Redis,MyBatis,Kubernetes,RocketMQ,Elasticsearch";
        String prose = "负责招聘平台后端服务的设计与开发；参与微服务架构搭建与优化";
        List<String> highlights = List.of("微服务架构搭建与优化", "五险一金，年度旅游");

        // 名称和技能里全是英文技术名，但正文是中文：照样要对照原文
        JobDetail.Detail detail = JobDetail.grounded(
                JobDetail.normalize(highlights, null, null, null), "Java后端开发工程师 " + skills + "\n" + prose, prose);

        assertTrue(detail.highlights().isEmpty(), "只剩一条真的，不够一个板块：" + detail.highlights());
    }

    @Test
    void groundingRatioCountsChineseWordPairsAndWholeEnglishWords() {
        assertEquals(1.0, JobDetail.ratio("微服务架构搭建", JobDetail.grams(SOURCE)));
        assertEquals(0.0, JobDetail.ratio("年度旅游", JobDetail.grams(SOURCE)));
        // saas、平台 在原文里，旅游、游平 不在
        double partial = JobDetail.ratio("SaaS 旅游平台", JobDetail.grams(SOURCE));
        assertEquals(0.5, partial, 1e-9);
    }

    @Test
    void listsRoundTripThroughJson() {
        assertEquals("[\"Java\",\"MySQL\"]", JobDetail.toJson(List.of("Java", "MySQL")));
        assertNull(JobDetail.toJson(List.of()));
        assertNull(JobDetail.toJson(null));
        assertEquals(List.of("Java", "MySQL"), JobDetail.listFromJson("[\"Java\", \"MySQL\"]"));
        assertEquals(List.of(), JobDetail.listFromJson(null));
        assertEquals(List.of(), JobDetail.listFromJson("not json"));
        // 数组里混了不是字符串的项：只留字符串
        assertEquals(List.of("Java"), JobDetail.listFromJson("[\"Java\", 3, null]"));
    }
}
