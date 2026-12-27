package com.recruit.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.recruit.common.auth.AuthInterceptor;
import com.recruit.common.auth.UserContext;
import com.recruit.common.cache.CacheKeys;
import com.recruit.common.category.CompanyNatures;
import com.recruit.common.exception.BusinessException;
import com.recruit.user.dto.ChangePasswordRequest;
import com.recruit.user.dto.CompanyRequest;
import com.recruit.user.dto.SeekerProfileRequest;
import com.recruit.user.entity.Company;
import com.recruit.user.entity.SeekerProfile;
import com.recruit.user.entity.User;
import com.recruit.user.mapper.CompanyMapper;
import com.recruit.user.mapper.SeekerProfileMapper;
import com.recruit.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 个人资料服务: 求职者档案、企业信息、修改密码
 */
@Service
@RequiredArgsConstructor
public class ProfileService {

    private final UserMapper userMapper;
    private final SeekerProfileMapper seekerProfileMapper;
    private final CompanyMapper companyMapper;
    private final PasswordEncoder passwordEncoder;
    private final StringRedisTemplate redisTemplate;

    public SeekerProfile getSeekerProfile() {
        Long userId = UserContext.userId();
        SeekerProfile profile = seekerProfileMapper.selectOne(
                new LambdaQueryWrapper<SeekerProfile>().eq(SeekerProfile::getUserId, userId));
        if (profile == null) {
            profile = new SeekerProfile();
            profile.setUserId(userId);
            profile.setWorkYears(0);
            seekerProfileMapper.insert(profile);
        }
        return profile;
    }

    public SeekerProfile updateSeekerProfile(SeekerProfileRequest req) {
        SeekerProfile profile = getSeekerProfile();
        // 手机号和邮箱在账号上，不在档案表里：传了才改，并且不能和别的账号重复。
        // 先校验它们——有问题就在这里报错，档案还不动
        User user = userMapper.selectById(profile.getUserId());
        boolean contactChanged = user != null && updateContacts(user, req.phone(), req.email());
        profile.setRealName(req.realName());
        profile.setGender(req.gender());
        profile.setCity(req.city());
        profile.setEducation(req.education());
        profile.setSchool(req.school());
        profile.setMajor(req.major());
        profile.setWorkYears(req.workYears() == null ? 0 : req.workYears());
        profile.setSkills(req.skills());
        profile.setSelfIntro(req.selfIntro());
        seekerProfileMapper.updateById(profile);
        if (contactChanged) {
            userMapper.updateById(user);
        }
        clearRecommendation(profile.getUserId());
        return profile;
    }

    /**
     * 档案变了：没有简历的求职者是按档案推荐的，上一次的推荐结果就不能再用了。
     * 推荐结果缓存在 Redis 里，由 biz-service 写入；键的名字两边共用 CacheKeys
     */
    private void clearRecommendation(Long userId) {
        redisTemplate.delete(CacheKeys.recommend(userId));
    }

    /**
     * 用简历解析出来的信息补全档案：只填还空着的项，本人填过的保留。
     * 手机号、邮箱同理——账号上没有、简历上有，才补上。返回填了哪几项，页面据此提示“已根据简历自动填写”
     */
    public Map<String, Object> fillSeekerProfile(Map<String, Object> parsed) {
        SeekerProfile profile = getSeekerProfile();
        List<String> filled = ProfileFill.fill(profile, parsed);
        if (!filled.isEmpty()) {
            seekerProfileMapper.updateById(profile);
            clearRecommendation(profile.getUserId());
        }
        User user = userMapper.selectById(profile.getUserId());
        if (user != null) {
            String phone = blank(user.getPhone()) ? ProfileFill.phone(parsed) : null;
            String email = blank(user.getEmail()) ? ProfileFill.email(parsed) : null;
            if (updateContacts(user, phone, email)) {
                userMapper.updateById(user);
                if (phone != null) {
                    filled.add("手机号");
                }
                if (email != null) {
                    filled.add("邮箱");
                }
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("filled", filled);
        result.put("profile", profile);
        return result;
    }

    /** 改账号上的手机号和邮箱：传了才改；格式不对、已被别的账号使用的直接拒绝。返回是否有改动 */
    private boolean updateContacts(User user, String phone, String email) {
        boolean changed = false;
        if (StringUtils.hasText(phone)) {
            String digits = phone.replaceAll("[\\s-]", "");
            if (!digits.matches("^1\\d{10}$")) {
                throw new BusinessException(400, "手机号格式不对，应为 11 位手机号");
            }
            if (!digits.equals(user.getPhone())) {
                ensureUnused(User::getPhone, digits, "手机号");
                user.setPhone(digits);
                changed = true;
            }
        }
        if (StringUtils.hasText(email)) {
            String value = email.trim();
            if (!value.matches("^[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+$")) {
                throw new BusinessException(400, "邮箱格式不对");
            }
            if (!value.equals(user.getEmail())) {
                ensureUnused(User::getEmail, value, "邮箱");
                user.setEmail(value);
                changed = true;
            }
        }
        return changed;
    }

    private void ensureUnused(SFunction<User, ?> column, String value, String label) {
        Long others = userMapper.selectCount(new LambdaQueryWrapper<User>()
                .eq(column, value).ne(User::getId, UserContext.userId()));
        if (others > 0) {
            throw new BusinessException(400, "该" + label + "已被其它账号使用");
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    public Company getCompany() {
        Long userId = UserContext.userId();
        Company company = companyMapper.selectOne(
                new LambdaQueryWrapper<Company>().eq(Company::getHrUserId, userId).last("LIMIT 1"));
        if (company == null) {
            company = new Company();
            company.setHrUserId(userId);
            company.setName("未命名企业");
            companyMapper.insert(company);
        }
        return company;
    }

    public Company updateCompany(CompanyRequest req) {
        // 先校验公司性质，不在名单里就拒绝，企业信息还不动
        String nature = CompanyNatures.normalize(req.nature());
        Company company = getCompany();
        company.setName(req.name());
        company.setIndustry(req.industry());
        company.setScale(req.scale());
        company.setNature(nature);
        company.setCity(req.city());
        company.setAddress(req.address());
        company.setWebsite(req.website());
        company.setDescription(req.description());
        companyMapper.updateById(company);
        return company;
    }

    public void changePassword(ChangePasswordRequest req) {
        Long userId = UserContext.userId();
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(401, "用户不存在");
        }
        if (!passwordEncoder.matches(req.oldPassword(), user.getPassword())) {
            throw new BusinessException(400, "原密码错误");
        }
        user.setPassword(passwordEncoder.encode(req.newPassword()));
        userMapper.updateById(user);
        // 修改密码后强制重新登录
        redisTemplate.delete(AuthInterceptor.TOKEN_REDIS_PREFIX + userId);
    }
}
