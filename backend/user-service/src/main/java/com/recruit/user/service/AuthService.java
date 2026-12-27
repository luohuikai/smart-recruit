package com.recruit.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.recruit.common.auth.AuthInterceptor;
import com.recruit.common.auth.UserContext;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.util.JwtUtil;
import com.recruit.user.dto.LoginRequest;
import com.recruit.user.dto.LoginResponse;
import com.recruit.user.dto.RegisterHrRequest;
import com.recruit.user.dto.RegisterSeekerRequest;
import com.recruit.user.dto.UserInfo;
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
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 认证服务: 求职者注册登录、企业HR注册登录、登出、当前用户信息
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    /** 一个格式合法的固定 BCrypt 哈希（明文是什么不重要），仅用于账号不存在时消耗等量的校验时间 */
    private static final String DUMMY_PASSWORD_HASH =
            "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";

    private final UserMapper userMapper;
    private final SeekerProfileMapper seekerProfileMapper;
    private final CompanyMapper companyMapper;
    private final PasswordEncoder passwordEncoder;
    private final StringRedisTemplate redisTemplate;
    private final JwtUtil jwtUtil;
    private final LoginGuard loginGuard;

    /** 注册要同时写入用户和档案两张表，必须在一个事务里 */
    @Transactional(rollbackFor = Exception.class)
    public LoginResponse registerSeeker(RegisterSeekerRequest req) {
        checkUsernameUnique(req.username());
        User user = new User();
        user.setUsername(req.username());
        user.setPassword(passwordEncoder.encode(req.password()));
        user.setRole("SEEKER");
        user.setNickname(StringUtils.hasText(req.nickname()) ? req.nickname() : req.username());
        user.setPhone(req.phone());
        user.setEmail(req.email());
        user.setStatus(1);
        userMapper.insert(user);

        SeekerProfile profile = new SeekerProfile();
        profile.setUserId(user.getId());
        profile.setWorkYears(0);
        seekerProfileMapper.insert(profile);
        return buildLoginResponse(user);
    }

    /** 注册要同时写入用户和企业两张表，必须在一个事务里 */
    @Transactional(rollbackFor = Exception.class)
    public LoginResponse registerHr(RegisterHrRequest req) {
        checkUsernameUnique(req.username());
        User user = new User();
        user.setUsername(req.username());
        user.setPassword(passwordEncoder.encode(req.password()));
        user.setRole("HR");
        user.setNickname(StringUtils.hasText(req.nickname()) ? req.nickname() : req.username());
        user.setPhone(req.phone());
        user.setEmail(req.email());
        user.setStatus(1);
        userMapper.insert(user);

        Company company = new Company();
        company.setHrUserId(user.getId());
        company.setName(req.companyName());
        companyMapper.insert(company);
        return buildLoginResponse(user);
    }

    public LoginResponse login(LoginRequest req) {
        loginGuard.assertNotLocked(req.username());
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getUsername, req.username()));
        boolean passwordOk;
        if (user == null) {
            // 账号不存在时也做一次哈希校验，避免用响应时间区分"账号不存在"和"密码错误"
            passwordEncoder.matches(req.password(), DUMMY_PASSWORD_HASH);
            passwordOk = false;
        } else {
            passwordOk = passwordEncoder.matches(req.password(), user.getPassword());
        }
        if (!passwordOk) {
            loginGuard.recordFailure(req.username());
            throw new BusinessException(400, "用户名或密码错误");
        }
        loginGuard.clear(req.username());
        if (user.getStatus() != null && user.getStatus() == 0) {
            throw new BusinessException(403, "账号已被禁用，请联系管理员");
        }
        return buildLoginResponse(user);
    }

    public void logout() {
        redisTemplate.delete(AuthInterceptor.TOKEN_REDIS_PREFIX + UserContext.userId());
    }

    public Map<String, Object> info() {
        Long userId = UserContext.userId();
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(401, "用户不存在");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("user", toUserInfo(user));
        if ("SEEKER".equals(user.getRole())) {
            SeekerProfile profile = seekerProfileMapper.selectOne(
                    new LambdaQueryWrapper<SeekerProfile>().eq(SeekerProfile::getUserId, userId));
            result.put("seekerProfile", profile);
        } else if ("HR".equals(user.getRole())) {
            Company company = companyMapper.selectOne(
                    new LambdaQueryWrapper<Company>().eq(Company::getHrUserId, userId).last("LIMIT 1"));
            result.put("company", company);
        }
        return result;
    }

    private void checkUsernameUnique(String username) {
        Long count = userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getUsername, username));
        if (count > 0) {
            throw new BusinessException(400, "用户名已存在");
        }
    }

    private LoginResponse buildLoginResponse(User user) {
        String token = jwtUtil.generate(user.getId(), user.getUsername(), user.getRole());
        redisTemplate.opsForValue().set(AuthInterceptor.TOKEN_REDIS_PREFIX + user.getId(), token, 24, TimeUnit.HOURS);
        Long companyId = null;
        if ("HR".equals(user.getRole())) {
            Company company = companyMapper.selectOne(
                    new LambdaQueryWrapper<Company>().eq(Company::getHrUserId, user.getId()).last("LIMIT 1"));
            if (company != null) {
                companyId = company.getId();
            }
        }
        return new LoginResponse(token, toUserInfo(user), companyId);
    }

    private UserInfo toUserInfo(User user) {
        return new UserInfo(user.getId(), user.getUsername(), user.getNickname(), user.getRole(),
                user.getAvatar(), user.getPhone(), user.getEmail());
    }
}
