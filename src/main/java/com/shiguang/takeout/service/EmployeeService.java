package com.shiguang.takeout.service;

import com.shiguang.takeout.common.BaseContext;
import com.shiguang.takeout.common.BusinessException;
import com.shiguang.takeout.common.JwtUtil;
import com.shiguang.takeout.common.ResultCode;
import com.shiguang.takeout.dto.AdminLoginDTO;
import com.shiguang.takeout.dto.PasswordDTO;
import com.shiguang.takeout.entity.Employee;
import com.shiguang.takeout.mapper.EmployeeMapper;
import com.shiguang.takeout.vo.AdminLoginVO;
import com.shiguang.takeout.vo.BatchDisableVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * 管理端账号业务：登录、新增账号、改密码
 */
@Service
@RequiredArgsConstructor
public class EmployeeService {

    /** 新增账号时的默认密码 */
    private static final String DEFAULT_PASSWORD = "123456";

    private final EmployeeMapper employeeMapper;
    private final BCryptPasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;

    /** 登录失败次数限制（README 练习 2 新增） */
    private final LoginAttemptService loginAttemptService;

    /**
     * 登录：五道关卡，缺一不可
     *
     * ⓪ 这个账号是不是还在锁定中（练习 2 新增，放在最前面）
     * ① 账号存在吗
     * ② 密码对得上吗
     * ③ 账号被停用了吗
     * ④ 签发令牌
     *
     * 注意 ① 和 ② 的报错文案完全一样 —— 这是刻意的。
     * 如果 ① 提示「账号不存在」、② 提示「密码错误」，攻击者就能靠报错差异
     * 一个个试出哪些账号是真实存在的（这叫「账号枚举」）。
     * 现在两处都走同一个 fail() 方法，连「还可以尝试 N 次」都一模一样，
     * 所以即使加了失败次数限制，也依然不泄露账号是否存在。
     */
    public AdminLoginVO login(AdminLoginDTO dto) {
        String username = dto.getUsername().trim();
        String limitKey = "admin:" + username;

        // ⓪ 先看是否被锁。锁定期间直接挡回去，连密码都不比对，
        //    否则攻击者可以继续用「密码对不对」的耗时差异做判断
        if (loginAttemptService.isLocked(limitKey)) {
            throw new BusinessException(ResultCode.ACCOUNT_LOCKED, "密码错误次数过多，账号已锁定，请 "
                    + loginAttemptService.lockRemainingSeconds(limitKey) + " 秒后再试");
        }

        // ① 查账号。trim() 去掉用户误输入的首尾空格
        Employee employee = employeeMapper.getByUsername(username);
        if (employee == null) {
            throw fail(limitKey, "账号或密码错误");
        }

        // ② 校验密码：不是解密比对，而是把明文再算一遍哈希，比较结果
        if (!passwordEncoder.matches(dto.getPassword(), employee.getPassword())) {
            throw fail(limitKey, "账号或密码错误");
        }

        // 密码正确 —— 说明是本人，失败计数清零（否则「昨天错 2 次 + 今天错 3 次」会误锁）
        loginAttemptService.recordSuccess(limitKey);

        // ③ 校验状态：密码对了，但账号可能已被管理员停用
        if (employee.getStatus() != null && employee.getStatus() == 0) {
            throw new BusinessException(ResultCode.ACCOUNT_DISABLED, "该账号已被禁用，请联系管理员");
        }

        // ④ 签发令牌。用管理端密钥签名，用户端接口验不过
        String token = jwtUtil.createAdminToken(employee.getId(), employee.getUsername(), employee.getName());
        return new AdminLoginVO(token, employee.getId(), employee.getUsername(), employee.getName(), employee.getRole());
    }

    /**
     * 记一次失败并组装异常（练习 2）
     *
     * 把「记账 + 拼文案」收在一个方法里，是为了让「账号不存在」和「密码错误」
     * 两条分支走到同一个出口，报错文案才不会因为手滑写出差异。
     *
     * @param limitKey 计数键，形如 admin:admin
     * @param message  基础文案，两条分支都传「账号或密码错误」
     */
    private BusinessException fail(String limitKey, String message) {
        LoginAttemptService.FailureState state = loginAttemptService.recordFailure(limitKey);
        if (state.locked()) {
            return new BusinessException(ResultCode.ACCOUNT_LOCKED, "密码连续错误 " + state.failCount() + " 次，账号已锁定 "
                    + state.lockRemainingSeconds() / 60 + " 分钟");
        }
        return new BusinessException(ResultCode.PASSWORD_ERROR, message + "，还可以尝试 " + state.remaining() + " 次");
    }

    /** 查当前登录人。返回前把密码哈希抹掉，避免跟着响应泄露出去 */
    public Employee getById(Long id) {
        Employee e = employeeMapper.getById(id);
        if (e != null) {
            e.setPassword(null);
        }
        return e;
    }

    /**
     * 新增账号（管理端的「注册」）
     *
     * 三个关键动作：
     *   1. 查重 —— 应用层先挡一次
     *   2. encode —— 明文转哈希，绝不明文入库
     *   3. 兜底 —— 数据库唯一索引 uk_employee_username 挡住并发插入
     */
    public void save(Employee employee) {
        if (!StringUtils.hasText(employee.getUsername())) {
            throw new BusinessException("请输入登录账号");
        }
        if (!StringUtils.hasText(employee.getName())) {
            throw new BusinessException("请输入姓名");
        }
        if (employeeMapper.countByUsername(employee.getUsername().trim(), null) > 0) {
            throw new BusinessException("账号已存在，请更换");
        }

        // 没填密码就用默认密码
        String raw = StringUtils.hasText(employee.getPassword()) ? employee.getPassword() : DEFAULT_PASSWORD;

        employee.setUsername(employee.getUsername().trim());
        // ★ 核心：明文 → BCrypt 哈希。同一个密码每次 encode 结果都不同（因为盐随机）
        employee.setPassword(passwordEncoder.encode(raw));
        employee.setRole(StringUtils.hasText(employee.getRole()) ? employee.getRole() : "EMPLOYEE");
        employee.setStatus(employee.getStatus() == null ? 1 : employee.getStatus());

        employeeMapper.insert(employee);
    }

    /**
     * 修改密码
     *
     * 必须先验原密码，否则令牌被盗后攻击者可以直接改密占号。
     */
    public void changePassword(Long id, PasswordDTO dto) {
        Employee employee = employeeMapper.getById(id);
        if (employee == null) {
            throw new BusinessException("账号不存在");
        }
        if (!passwordEncoder.matches(dto.getOldPassword(), employee.getPassword())) {
            throw new BusinessException(ResultCode.PASSWORD_ERROR, "原密码不正确");
        }
        if (dto.getNewPassword().length() < 6) {
            throw new BusinessException("新密码至少 6 位");
        }

        Employee update = new Employee();
        update.setId(id);
        update.setPassword(passwordEncoder.encode(dto.getNewPassword()));
        employeeMapper.update(update);
    }

    /**
     * 条件列表：name → 姓名模糊、status → 状态等值，两个参数都可以不传。
     *
     * 不传 = 不按这个条件过滤，所以「都不传」自然就是查全部，
     * 「只传一个」就是按这一个条件过滤，不需要为每种组合单独写一个方法。
     *
     * 姓名先去掉首尾空格再拿去匹配：用户从页面输入框里多打了一个空格，
     * 不应该因此查不到人。空串/全空格的 name 交给 XML 里的 name != '' 判断忽略掉。
     *
     * 返回前统一抹掉 password 哈希 —— 列表里同样不能泄露密码，和 getById 保持一致。
     */
    public List<Employee> list(String name, Integer status) {
        String keyword = name == null ? null : name.trim();
        List<Employee> list = employeeMapper.list(keyword, status);
        list.forEach(e -> e.setPassword(null));
        return list;
    }

    /**
     * 批量停用账号
     *
     * 规则（按顺序）：
     *   1. id 列表不能为空，单批不超过 100 条；
     *   2. 每个 id 必须是正整数，重复的 id 去重；
     *   3. 操作人（当前登录账号）必须还存在且仍处于启用状态；
     *   4. 不能停用当前登录的账号自己；
     *   5. 交给 Mapper 用一条 UPDATE 完成，返回实际更新行数。
     *
     * 返回 BatchDisableVO：updatedCount 是实际改成停用的行数，不是传入的 id 数。
     */
    public BatchDisableVO disable(List<Long> ids) {
        // 1. 列表非空、单批上限
        if (ids == null || ids.isEmpty()) {
            throw new BusinessException("请选择要停用的账号");
        }
        if (ids.size() > 100) {
            throw new BusinessException("单次最多停用 100 个账号");
        }

        // 2. 每项必须是正整数，并顺便去重
        List<Long> cleanIds = new ArrayList<>();
        for (Long id : ids) {
            if (id == null || id <= 0) {
                throw new BusinessException("账号编号必须为正整数");
            }
            if (!cleanIds.contains(id)) {
                cleanIds.add(id);
            }
        }

        // 3. 操作人仍然启用：被停用的管理员，手里的旧令牌也不能再操作
        Long currentId = BaseContext.getCurrentId();
        Employee operator = currentId == null ? null : employeeMapper.getById(currentId);
        if (operator == null || operator.getStatus() == null || operator.getStatus() != 1) {
            throw new BusinessException(ResultCode.UNAUTHORIZED, "当前登录账号已被停用，请重新登录");
        }

        // 4. 不能停用当前登录账号自己（否则会把自己锁在外面）
        if (cleanIds.contains(currentId)) {
            throw new BusinessException("不能停用当前登录的账号");
        }

        // 5. 一条 UPDATE 把选中的启用账号批量置 0
        return new BatchDisableVO(employeeMapper.disableByIds(cleanIds));
    }
}
