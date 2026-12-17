package com.shiguang.takeout.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 登录失败次数限制（对应 README 练习 2：5 分钟内失败 5 次就锁定）
 *
 * 改造前的问题：
 *   登录接口可以无限次试密码。攻击者拿一个字典，每秒试十几次，
 *   一晚上就能把「123456」「abc123」这类弱口令全试一遍。
 *
 * 改造后的规则：
 *   同一个账号，连续失败 5 次 → 锁定 5 分钟；
 *   5 分钟是从「第一次失败」开始算的窗口，超过窗口没到 5 次，计数从头再来；
 *   登录成功后计数清零。
 *
 * 为什么用 ConcurrentHashMap 而不是普通 HashMap？
 *   登录请求是并发的，普通 HashMap 在扩容时可能丢数据甚至死循环，
 *   ConcurrentHashMap 的 compute 是原子操作，多线程同时失败也不会少记一次。
 *
 * 为什么把计数放在内存里？
 *   单机演示够用。真实集群部署时每个实例各存一份，用户可以从 A 机器绕到 B 机器，
 *   所以生产环境要换成 Redis（key 带 TTL，天然过期），或者把计数落到数据库。
 */
@Service
public class LoginAttemptService {

    private static final Logger log = LoggerFactory.getLogger(LoginAttemptService.class);

    /** 失败多少次触发锁定（默认 5，可在 application.yml 里改） */
    @Value("${takeout.login-limit.max-fail-count:5}")
    private int maxFailCount;

    /** 计数窗口：从第一次失败开始算，超过这个时间没攒够次数就清零（默认 5 分钟） */
    @Value("${takeout.login-limit.window:300000}")
    private long windowMillis;

    /** 锁定时长（默认 5 分钟） */
    @Value("${takeout.login-limit.lock:300000}")
    private long lockMillis;

    /** 计数键 → 失败记录。管理端用 "admin:账号"，用户端用 "user:手机号"，两端互不影响 */
    private final Map<String, Attempt> attempts = new ConcurrentHashMap<>();

    /**
     * 这个账号现在是不是锁着的
     *
     * 注意：这个方法只读，不修改计数 —— 锁定期间连密码都不用比，直接挡回去。
     */
    public boolean isLocked(String key) {
        Attempt attempt = attempts.get(key);
        return attempt != null && attempt.lockedUntil > System.currentTimeMillis();
    }

    /** 还要锁多少秒（已经解锁返回 0） */
    public long lockRemainingSeconds(String key) {
        Attempt attempt = attempts.get(key);
        if (attempt == null) {
            return 0;
        }
        long left = attempt.lockedUntil - System.currentTimeMillis();
        return left <= 0 ? 0 : (left + 999) / 1000;   // 向上取整，避免显示 0 秒却还锁着
    }

    /**
     * 记一次失败，返回记账后的状态
     *
     * compute 是原子操作：判断和累加在同一个线程里完成，
     * 所以两个并发请求同时失败时不会出现「都读到 4，都写成 5」的丢更新。
     */
    public FailureState recordFailure(String key) {
        long now = System.currentTimeMillis();
        Attempt attempt = attempts.compute(key, (k, old) -> {
            if (old == null || now - old.firstFailAt > windowMillis) {
                // 第一次失败，或者上一轮窗口已经过期 —— 重新开一个窗口
                return new Attempt(1, now);
            }
            old.failCount++;
            if (old.failCount >= maxFailCount) {
                old.lockedUntil = now + lockMillis;
            }
            return old;
        });

        boolean locked = attempt.lockedUntil > now;
        int remaining = Math.max(0, maxFailCount - attempt.failCount);
        log.warn("登录失败：key={}，{} 分钟内已失败 {} 次，{}{}", key, windowMillis / 60000, attempt.failCount,
                locked ? "账号已锁定 " + lockMillis / 60000 + " 分钟"
                        : "还可以尝试 " + remaining + " 次",
                "");
        pruneIfNeeded(now);
        return new FailureState(attempt.failCount, remaining, locked,
                locked ? Math.max(1, (attempt.lockedUntil - now + 999) / 1000) : 0);
    }

    /** 登录成功：把失败计数清零，否则「昨天错 2 次 + 今天错 3 次」会误锁 */
    public void recordSuccess(String key) {
        if (attempts.remove(key) != null) {
            log.info("登录成功：key={}，失败计数已清零", key);
        }
    }

    /**
     * 顺手清理失效记录
     *
     * 内存里的 Map 不会自己过期。用户不登录成功就永远不会被 remove，
     * 长期跑下去会一直涨。所以超过 1000 条时扫一遍，把「已解锁且窗口过期」的删掉。
     */
    private void pruneIfNeeded(long now) {
        if (attempts.size() <= 1000) {
            return;
        }
        attempts.entrySet().removeIf(e -> e.getValue().lockedUntil <= now
                && now - e.getValue().firstFailAt > windowMillis);
    }

    /** 一条失败记录：次数 + 窗口起点 + 锁定到期时间 */
    private static final class Attempt {

        private int failCount;
        private final long firstFailAt;
        private long lockedUntil;

        private Attempt(int failCount, long firstFailAt) {
            this.failCount = failCount;
            this.firstFailAt = firstFailAt;
        }
    }

    /**
     * 记账结果，交给 Service 决定报什么错
     *
     * @param failCount           当前失败次数
     * @param remaining           还能再试几次（已锁定则为 0）
     * @param locked              这次失败之后是否被锁定
     * @param lockRemainingSeconds 锁定还剩多少秒
     */
    public record FailureState(int failCount, int remaining, boolean locked, long lockRemainingSeconds) {
    }
}
