package com.recruit.user.service;

import com.recruit.user.entity.SeekerProfile;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 用简历解析结果补全档案：只填空着的项，本人填过的不覆盖；学历、年限、技能这些写法不一的值要归一
 */
class ProfileFillTest {

    /** 一份简历解析出来的结果，键和 agent-service 的解析提示词一致 */
    private static Map<String, Object> parsedResume() {
        Map<String, Object> parsed = new HashMap<>();
        parsed.put("name", "王小明");
        parsed.put("phone", "138 1234 5678");
        parsed.put("email", "wangxm@example.com");
        parsed.put("education", "大学本科");
        parsed.put("school", "扬州大学");
        parsed.put("major", "软件工程");
        parsed.put("workYears", "3年");
        parsed.put("city", "上海");
        parsed.put("skills", List.of("Java", "Spring Boot", "MySQL", "Java"));
        parsed.put("summary", "三年后端开发经验，熟悉微服务架构。");
        return parsed;
    }

    /** 各项都填好了的档案 */
    private static SeekerProfile fullProfile() {
        SeekerProfile profile = new SeekerProfile();
        profile.setRealName("小明");
        profile.setCity("北京");
        profile.setEducation("硕士");
        profile.setSchool("南京大学");
        profile.setMajor("计算机科学");
        profile.setWorkYears(5);
        profile.setSkills("Go");
        profile.setSelfIntro("你好");
        return profile;
    }

    private static String educationOf(Object value) {
        SeekerProfile profile = new SeekerProfile();
        ProfileFill.fill(profile, Map.of("education", value == null ? "" : value));
        return profile.getEducation() == null ? "" : profile.getEducation();
    }

    private static int yearsOf(Object value) {
        SeekerProfile profile = new SeekerProfile();
        profile.setWorkYears(0);
        // 用 HashMap 是因为要能放 null（Map.of 不允许）
        Map<String, Object> parsed = new HashMap<>();
        parsed.put("workYears", value);
        ProfileFill.fill(profile, parsed);
        return profile.getWorkYears();
    }

    @Test
    void anEmptyProfileIsFilledFromTheResume() {
        SeekerProfile profile = new SeekerProfile();
        profile.setWorkYears(0);

        List<String> filled = ProfileFill.fill(profile, parsedResume());

        assertEquals(List.of("姓名", "城市", "学历", "学校", "专业", "工作年限", "技能", "自我介绍"), filled);
        assertEquals("王小明", profile.getRealName());
        assertEquals("上海", profile.getCity());
        assertEquals("本科", profile.getEducation());
        assertEquals("扬州大学", profile.getSchool());
        assertEquals("软件工程", profile.getMajor());
        assertEquals(3, profile.getWorkYears());
        // 重复的技能只留一个
        assertEquals("Java, Spring Boot, MySQL", profile.getSkills());
        assertEquals("三年后端开发经验，熟悉微服务架构。", profile.getSelfIntro());
        // 性别简历里解析不出来，保持原样
        assertNull(profile.getGender());
    }

    @Test
    void whatTheSeekerAlreadyFilledIsKept() {
        SeekerProfile profile = new SeekerProfile();
        profile.setRealName("小明");
        profile.setCity("北京");
        profile.setWorkYears(5);

        List<String> filled = ProfileFill.fill(profile, parsedResume());

        assertEquals(List.of("学历", "学校", "专业", "技能", "自我介绍"), filled);
        assertEquals("小明", profile.getRealName());
        assertEquals("北京", profile.getCity());
        assertEquals(5, profile.getWorkYears());
    }

    @Test
    void aFullProfileStaysUntouched() {
        SeekerProfile profile = fullProfile();

        assertEquals(List.of(), ProfileFill.fill(profile, parsedResume()));
        assertEquals("小明", profile.getRealName());
        assertEquals("硕士", profile.getEducation());
        assertEquals("Go", profile.getSkills());
        assertEquals(5, profile.getWorkYears());
    }

    @Test
    void anEmptyOrMissingParseResultFillsNothing() {
        SeekerProfile profile = new SeekerProfile();

        assertEquals(List.of(), ProfileFill.fill(profile, null));
        assertEquals(List.of(), ProfileFill.fill(profile, Map.of()));
        assertNull(profile.getRealName());
    }

    @Test
    void educationIsNormalisedToTheWordsTheProfileUses() {
        assertEquals("硕士", educationOf("硕士研究生"));
        assertEquals("硕士", educationOf("研究生"));
        assertEquals("博士", educationOf("博士研究生"));
        assertEquals("本科", educationOf("大学本科"));
        assertEquals("本科", educationOf("学士"));
        assertEquals("大专", educationOf("高职专科"));
        // 认不出来的原样保留，不硬归类
        assertEquals("MBA", educationOf("MBA"));
        assertEquals("", educationOf(null));
        assertEquals("", educationOf("  "));
    }

    @Test
    void workYearsTakeTheFirstNumber() {
        assertEquals(3, yearsOf("3年"));
        assertEquals(3, yearsOf("3-5年"));
        assertEquals(4, yearsOf(4));
        // 没有数字的不填，保持 0
        assertEquals(0, yearsOf("应届毕业生"));
        assertEquals(0, yearsOf(null));
        // 明显离谱的数封顶
        assertEquals(50, yearsOf("60"));
    }

    @Test
    void aLongSummaryIsCutToFitTheColumn() {
        SeekerProfile profile = new SeekerProfile();
        Map<String, Object> parsed = new HashMap<>();
        parsed.put("summary", "很".repeat(1000));

        ProfileFill.fill(profile, parsed);

        assertEquals(300, profile.getSelfIntro().length());
    }

    @Test
    void phoneAndEmailAreAcceptedOnlyWhenWellFormed() {
        Map<String, Object> parsed = parsedResume();
        assertEquals("13812345678", ProfileFill.phone(parsed));
        assertEquals("wangxm@example.com", ProfileFill.email(parsed));

        parsed.put("phone", "12345");
        parsed.put("email", "not-an-email");
        assertNull(ProfileFill.phone(parsed));
        assertNull(ProfileFill.email(parsed));
        assertNull(ProfileFill.phone(null));
        assertNull(ProfileFill.email(null));
    }
}
