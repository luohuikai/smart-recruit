package com.recruit.biz.util;

import com.recruit.biz.entity.Resume;
import com.recruit.biz.entity.SeekerProfile;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 发给 agent-service 的候选人档案：只含下游用得到的字段，姓名、联系方式、简介和经历描述都不发
 */
class CandidateProfilesTest {

    private static Resume resume(String parsedJson) {
        Resume resume = new Resume();
        resume.setId(1L);
        resume.setRawText("简历原文，不应该出现在任何下游调用里");
        resume.setParsedJson(parsedJson);
        return resume;
    }

    @Test
    void onlyFieldsTheDownstreamNeedsAreSent() {
        Map<String, Object> profile = CandidateProfiles.of(resume(
                "{\"name\":\"张三\",\"phone\":\"13800000000\",\"email\":\"a@b.com\",\"summary\":\"一段简介\","
                        + "\"education\":\"本科\",\"school\":\"测试大学\",\"major\":\"计算机\",\"workYears\":3,\"city\":\"杭州\","
                        + "\"skills\":[\"mysql\",\"Java\"],"
                        + "\"workExperience\":[{\"company\":\"某公司\",\"position\":\"后端\",\"period\":\"2022-2024\","
                        + "\"description\":\"负责订单服务的设计与实现\"}]}"));

        assertEquals(List.of("education", "school", "major", "workYears", "city", "skills", "workExperience"),
                new java.util.ArrayList<>(profile.keySet()));
        assertEquals("本科", profile.get("education"));
        assertEquals(3, profile.get("workYears"));
        assertEquals(List.of("mysql", "Java"), profile.get("skills"), "写法原样发出，归一在 agent-service 做");
        assertEquals(List.of(Map.of("company", "某公司", "position", "后端", "period", "2022-2024")),
                profile.get("workExperience"));
        for (String hidden : List.of("张三", "13800000000", "a@b.com", "一段简介", "负责订单服务")) {
            assertFalse(profile.toString().contains(hidden), hidden + " 不应该发给下游");
        }
    }

    @Test
    void missingOrBrokenParseResultMeansNoProfile() {
        assertNull(CandidateProfiles.of(resume(null)));
        assertNull(CandidateProfiles.of(resume("")));
        assertNull(CandidateProfiles.of(resume("{不是 JSON")));
        assertNull(CandidateProfiles.of(resume("[]")));
        assertNull(CandidateProfiles.of((Resume) null));
        // 解析结果只有姓名和简介：没有可用于匹配的事实
        Map<String, Object> bare = CandidateProfiles.of(resume("{\"name\":\"张三\",\"summary\":\"简介\"}"));
        assertEquals(List.of("workExperience"), new java.util.ArrayList<>(bare.keySet()));
    }

    @Test
    void seekerProfileIsUsedWhenThereIsNoResume() {
        SeekerProfile seeker = new SeekerProfile();
        seeker.setEducation("本科");
        seeker.setSkills("Java,MySQL");
        seeker.setWorkYears(2);

        Map<String, Object> profile = CandidateProfiles.of(seeker);

        assertEquals("本科", profile.get("education"));
        assertEquals(2, profile.get("workYears"));
        assertEquals("Java,MySQL", profile.get("skills"));
        assertNull(CandidateProfiles.of((SeekerProfile) null));
    }

    @Test
    void experienceShapesFromOlderParsesAreTolerated() {
        Map<String, Object> profile = CandidateProfiles.parse(
                "{\"workExperience\":[\"一段字符串\",{\"company\":\"某公司\",\"position\":\"后端\",\"other\":1},null,{}]}");

        List<?> experiences = (List<?>) profile.get("workExperience");
        assertEquals(2, experiences.size());
        assertEquals(Map.of("company", "某公司", "position", "后端"), experiences.get(0));
        assertTrue(((Map<?, ?>) experiences.get(1)).isEmpty());
    }
}
