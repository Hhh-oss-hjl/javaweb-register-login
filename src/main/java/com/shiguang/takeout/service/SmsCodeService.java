package com.shiguang.takeout.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 短信验证码服务（对应 README 练习 1：把验证码改成真的随机）
 *
 * 改造前的问题：
 *   UserAuthService 里的验证码是 application.yml 里写死的 123456，
 *   而且 sendCode 会把它放在响应里返回给前端 —— 等于告诉所有人「万能用验证码」。
 *
 * 改造后做了三件事：
 *   1. 真正随机：用 SecureRandom 生成 6 位数字（000000~999999），每次都不一样；
 *   2. 服务端存储：验证码按手机号存进 ConcurrentHashMap，带 5 分钟有效期；
 *   3. 不再回传前端：接口只回一句「验证码已发送」，验证码本身只打印到服务端控制台，
 *      模拟「发短信」这个动作，前端看不到，只能去查收短信（这里是看控制台）。
 *
 * 为什么不能把验证码返回给前端？
 *   验证码的意义是「证明这个手机号在你手里」。如果接口直接把验证码交给调用方，
 *   那么任何人只要知道别人的手机号，就能拿到验证码并登录，这道门等于没有。
 *
 * 为什么校验成功后要删掉？
 *   一次性使用。不删的话，同一个验证码在 5 分钟内可以被反复使用，
 *   一旦泄露（比如日志、录屏）就能被重复利用。
 */
@Service
public class SmsCodeService {

    private static final Logger log = LoggerFactory.getLogger(SmsCodeService.class);

    /** 6 位随机数，用 SecureRandom 而不是 Random：后者是可预测的伪随机序列 */
    private static final SecureRandom RANDOM = new SecureRandom();

    /** 验证码有效期（毫秒），默认 5 分钟，可在 application.yml 里配置 */
    @Value("${takeout.sms.code-expire:300000}")
    private long codeExpire;

    /** 手机号 → 验证码。ConcurrentHashMap 保证多个请求同时读写不会串 */
    private final Map<String, CodeEntry> codes = new ConcurrentHashMap<>();

    /**
     * 生成并「发送」验证码
     *
     * @return 生成的验证码。注意：只给服务端内部用（打日志），
     *         不要返回给 Controller 再塞进响应体
     */
    public String generate(String phone) {
        // %06d：不足 6 位前面补 0，例如 42 → 000042
        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        codes.put(phone, new CodeEntry(code, System.currentTimeMillis() + codeExpire));

        // ★ 这里就是「发短信」的位置。真实项目调用短信服务商接口，
        //   演示项目没有短信通道，打印到控制台，学生照着控制台输入即可。
        log.info("【模拟短信】手机号 {} 收到的验证码是 {}（{} 分钟内有效，不会返回给前端）",
                phone, code, codeExpire / 60000);
        return code;
    }

    /**
     * 校验验证码，校验通过即作废（一次性）
     *
     * 四种失败情况都返回 false，不区分原因：
     *   没发过验证码 / 已过期 / 已用过 / 填错了
     * 因为对调用方来说，这四种情况的可操作建议完全一样：重新获取验证码。
     */
    public boolean verify(String phone, String input) {
        if (phone == null || input == null || input.isBlank()) {
            return false;
        }
        CodeEntry entry = codes.get(phone);
        if (entry == null) {
            return false;
        }
        if (entry.expireAt < System.currentTimeMillis()) {
            codes.remove(phone);   // 顺手清掉过期数据，避免 Map 越存越多
            log.info("【模拟短信】手机号 {} 的验证码已过期", phone);
            return false;
        }
        if (!entry.code.equals(input.trim())) {
            return false;
        }
        codes.remove(phone);       // ★ 一次性：验证通过立即作废
        return true;
    }

    /** 登录成功后清掉残留的验证码 */
    public void invalidate(String phone) {
        codes.remove(phone);
    }

    /** 一条验证码记录：验证码本身 + 过期时间戳 */
    private static final class CodeEntry {

        private final String code;
        private final long expireAt;

        private CodeEntry(String code, long expireAt) {
            this.code = code;
            this.expireAt = expireAt;
        }
    }
}
