package com.shiguang.takeout.service;

import com.shiguang.takeout.common.BusinessException;
import com.shiguang.takeout.common.JwtUtil;
import com.shiguang.takeout.common.ResultCode;
import com.shiguang.takeout.dto.UserLoginDTO;
import com.shiguang.takeout.entity.User;
import com.shiguang.takeout.mapper.UserMapper;
import com.shiguang.takeout.vo.UserLoginVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 用户端登录：手机号 + 短信验证码
 *
 * 这个类是全篇最值得看的一段代码：注册和登录被合并成了同一个方法。
 *
 * 为什么可以合并？
 *   手机号 + 验证码的方式里，「能不能证明这个手机号是你的」这一步，
 *   登录和注册是完全一样的。既然已经验证过了，就没必要再让用户填一次表单。
 *
 * 流程：
 *   是否被锁定 → 验证码对不对 → 按手机号查人 → 查不到就插入 → 签发令牌
 *
 * ★ README 练习 1、练习 2 的改动都在这里：
 *   练习 1 —— 验证码改为 SmsCodeService 生成的 6 位随机数，只打印到控制台，不再回传前端；
 *   练习 2 —— 同一手机号验证码错 5 次锁定 5 分钟，交给 LoginAttemptService 记账。
 */
@Service
@RequiredArgsConstructor
public class UserAuthService {

    private final UserMapper userMapper;
    private final JwtUtil jwtUtil;

    /** 验证码的生成、存储、校验（练习 1 新增） */
    private final SmsCodeService smsCodeService;

    /** 失败次数计数（练习 2 新增） */
    private final LoginAttemptService loginAttemptService;

    /**
     * 发送验证码
     *
     * 改造前：固定返回 application.yml 里的 123456，还把它塞进响应体给前端。
     * 改造后：
     *   1. 生成 6 位随机数（SecureRandom，不可预测）；
     *   2. 存进 SmsCodeService，带 5 分钟有效期；
     *   3. 只打印到服务端控制台，模拟「短信发到手机上」，前端拿不到。
     *
     * 真实项目这里还应该调用短信服务商接口，并做频率限制
     * （同一手机号 60 秒一次、一天 10 次），否则短信费用会被刷爆。
     */
    public void sendCode(String phone) {
        if (phone == null || !phone.matches("^1[3-9]\\d{9}$")) {
            throw new BusinessException(ResultCode.PARAM_ERROR, "手机号格式不正确");
        }
        smsCodeService.generate(phone);
    }

    /**
     * 登录 / 注册
     */
    public UserLoginVO login(UserLoginDTO dto) {
        // ⓪ 先看这个手机号是不是因为连续输错验证码被锁了
        String limitKey = "user:" + dto.getPhone();
        if (loginAttemptService.isLocked(limitKey)) {
            throw new BusinessException(ResultCode.ACCOUNT_LOCKED, "验证码错误次数过多，请 "
                    + loginAttemptService.lockRemainingSeconds(limitKey) + " 秒后再试");
        }

        // ① 校验验证码：不再和固定的 123456 比较，而是查服务端存下来的那条随机验证码
        if (!smsCodeService.verify(dto.getPhone(), dto.getCode())) {
            LoginAttemptService.FailureState state = loginAttemptService.recordFailure(limitKey);
            if (state.locked()) {
                throw new BusinessException(ResultCode.ACCOUNT_LOCKED, "验证码连续错误 " + state.failCount() + " 次，账号已锁定 "
                        + state.lockRemainingSeconds() / 60 + " 分钟");
            }
            throw new BusinessException(ResultCode.CODE_ERROR, "验证码不正确，还可以尝试 " + state.remaining() + " 次");
        }

        // ② 按手机号查人
        User user = userMapper.getByPhone(dto.getPhone());
        boolean isNew = false;

        // ③ 查不到 —— 这就是新用户，就地完成注册
        if (user == null) {
            user = new User();
            user.setPhone(dto.getPhone());
            // 昵称自动生成：食光用户 + 手机后四位，例如「食光用户1111」
            user.setName("食光用户" + dto.getPhone().substring(7));
            userMapper.insert(user);
            isNew = true;
        }

        // ④ 登录成功，把失败计数清零
        loginAttemptService.recordSuccess(limitKey);

        // ⑤ 签发用户端令牌（用 user-secret，管理端接口验不过）
        String token = jwtUtil.createUserToken(user.getId());
        return new UserLoginVO(token, user.getId(), user.getPhone(), user.getName(), isNew);
    }

    public User getById(Long id) {
        return userMapper.getById(id);
    }
}
