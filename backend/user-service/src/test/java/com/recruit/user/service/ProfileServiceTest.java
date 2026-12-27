package com.recruit.user.service;

import com.recruit.common.auth.UserContext;
import com.recruit.common.cache.CacheKeys;
import com.recruit.common.exception.BusinessException;
import com.recruit.user.dto.CompanyRequest;
import com.recruit.user.dto.SeekerProfileRequest;
import com.recruit.user.entity.Company;
import com.recruit.user.entity.SeekerProfile;
import com.recruit.user.entity.User;
import com.recruit.user.mapper.CompanyMapper;
import com.recruit.user.mapper.SeekerProfileMapper;
import com.recruit.user.mapper.UserMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.mockito.ArgumentMatchers;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 求职者档案里的手机号和邮箱：可以改，但格式要对、不能和别的账号重复；不上传就不动。
 * 用简历补全档案时只填空着的项
 */
class ProfileServiceTest {

    private final UserMapper userMapper = mock(UserMapper.class);
    private final SeekerProfileMapper seekerProfileMapper = mock(SeekerProfileMapper.class);
    private final CompanyMapper companyMapper = mock(CompanyMapper.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    private final ProfileService service = new ProfileService(userMapper, seekerProfileMapper, companyMapper,
            passwordEncoder, redisTemplate);

    private User account;

    @BeforeEach
    void seeker() {
        UserContext.set(new UserContext.LoginUser(4L, "seeker01", "SEEKER"));
        account = new User();
        account.setId(4L);
        account.setRole("SEEKER");
        account.setPhone("13800000001");
        account.setEmail("old@example.com");
        when(userMapper.selectById(4L)).thenReturn(account);
    }

    @AfterEach
    void clearUser() {
        UserContext.clear();
    }

    private static SeekerProfileRequest request(String phone, String email) {
        return new SeekerProfileRequest("王小明", "男", "扬州", "本科", "扬州大学", "软件工程", 2,
                "Java", "你好", phone, email);
    }

    @Test
    void phoneAndEmailCanBeChangedWhenWellFormedAndUnused() {
        service.updateSeekerProfile(request("139 1234 5678", "new@example.com"));

        // 空格和横线去掉以后保存
        assertEquals("13912345678", account.getPhone());
        assertEquals("new@example.com", account.getEmail());
        verify(userMapper).updateById(account);
    }

    @Test
    void leavingPhoneAndEmailBlankKeepsThem() {
        service.updateSeekerProfile(request(null, ""));

        assertEquals("13800000001", account.getPhone());
        assertEquals("old@example.com", account.getEmail());
        verify(userMapper, never()).updateById(ArgumentMatchers.<User>any());
    }

    @Test
    void aMalformedPhoneIsRejectedBeforeTheProfileIsSaved() {
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.updateSeekerProfile(request("12345", null)));

        assertEquals(400, error.getCode());
        verify(seekerProfileMapper, never()).updateById(ArgumentMatchers.<SeekerProfile>any());
        verify(userMapper, never()).updateById(ArgumentMatchers.<User>any());
    }

    @Test
    void aMalformedEmailIsRejected() {
        assertEquals(400, assertThrows(BusinessException.class,
                () -> service.updateSeekerProfile(request(null, "not-an-email"))).getCode());
    }

    @Test
    void aPhoneUsedByAnotherAccountIsRejected() {
        when(userMapper.selectCount(any())).thenReturn(1L);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.updateSeekerProfile(request("13900000002", null)));

        assertEquals(400, error.getCode());
        assertTrue(error.getMessage().contains("已被其它账号使用"));
        assertEquals("13800000001", account.getPhone());
    }

    @Test
    void fillingFromAResumeOnlyTouchesWhatIsBlank() {
        SeekerProfile profile = new SeekerProfile();
        profile.setUserId(4L);
        profile.setRealName("小明");
        when(seekerProfileMapper.selectOne(any())).thenReturn(profile);

        Map<String, Object> result = service.fillSeekerProfile(Map.of(
                "name", "王小明", "city", "上海", "phone", "138 1111 2222", "email", "resume@example.com"));

        // 姓名本人填过，不覆盖；城市是空的，填上；手机号账号上已经有了，不动；邮箱只补格式对的
        assertEquals(List.of("城市"), result.get("filled"));
        assertEquals("小明", profile.getRealName());
        assertEquals("上海", profile.getCity());
        assertEquals("13800000001", account.getPhone());
        assertEquals("old@example.com", account.getEmail());
        verify(seekerProfileMapper).updateById(profile);
    }

    @Test
    void fillingAddsPhoneAndEmailWhenTheAccountHasNone() {
        SeekerProfile profile = new SeekerProfile();
        profile.setUserId(4L);
        when(seekerProfileMapper.selectOne(any())).thenReturn(profile);
        account.setPhone(null);
        account.setEmail("   ");

        Map<String, Object> result = service.fillSeekerProfile(Map.of(
                "name", "王小明", "phone", "13811112222", "email", "resume@example.com"));

        assertEquals(List.of("姓名", "手机号", "邮箱"), result.get("filled"));
        assertEquals("13811112222", account.getPhone());
        assertEquals("resume@example.com", account.getEmail());
        verify(userMapper).updateById(account);
    }

    @Test
    void nothingToFillMeansNothingIsSaved() {
        SeekerProfile profile = new SeekerProfile();
        profile.setUserId(4L);
        profile.setRealName("小明");
        when(seekerProfileMapper.selectOne(any())).thenReturn(profile);

        Map<String, Object> result = service.fillSeekerProfile(Map.of("name", "王小明"));

        assertEquals(List.of(), result.get("filled"));
        verify(seekerProfileMapper, never()).updateById(ArgumentMatchers.<SeekerProfile>any());
        verify(userMapper, never()).updateById(ArgumentMatchers.<User>any());
    }

    /** 档案变了，按档案算出来的推荐结果要清掉：没有简历的求职者是按档案推荐的 */
    @Test
    void savingTheProfileClearsTheCachedRecommendation() {
        service.updateSeekerProfile(request(null, null));

        verify(redisTemplate).delete(CacheKeys.recommend(4L));
    }

    @Test
    void theCompanyNatureMustBeOneOfTheKnownOnes() {
        UserContext.set(new UserContext.LoginUser(9L, "hr06", "HR"));
        Company company = new Company();
        company.setHrUserId(9L);
        when(companyMapper.selectOne(any())).thenReturn(company);

        service.updateCompany(new CompanyRequest("芯联智控科技有限公司", "智能硬件", "300-1000人", "国企", "成都", null, null, null));
        assertEquals("国企", company.getNature());

        BusinessException error = assertThrows(BusinessException.class, () -> service.updateCompany(
                new CompanyRequest("芯联智控科技有限公司", "智能硬件", "300-1000人", "世界五百强", "成都", null, null, null)));

        assertEquals(400, error.getCode());
        assertTrue(error.getMessage().contains("政府机关"), "提示里列出可以选的值");
        // 只保存了合法的那一次
        verify(companyMapper, times(1)).updateById(company);
    }
}
