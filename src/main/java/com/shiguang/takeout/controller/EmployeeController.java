package com.shiguang.takeout.controller;

import com.shiguang.takeout.common.Result;
import com.shiguang.takeout.entity.Employee;
import com.shiguang.takeout.service.EmployeeService;
import com.shiguang.takeout.vo.BatchDisableVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理端账号创建接口
 *
 * 这就是管理端的「注册」入口：由已登录的管理员在后台新增一个员工账号。
 * 和用户端的自助注册不同 —— 管理端不允许自己注册自己，
 * 只能由已有管理员开通，这是权限上的基本要求。
 *
 * 这个接口需要令牌（不在 excludePathPatterns 里），
 * 所以它也顺带演示了「带令牌才能调用受保护接口」。
 */
@RestController
@RequestMapping("/admin")
@RequiredArgsConstructor
public class EmployeeController {

    private final EmployeeService employeeService;

    /**
     * 新增员工账号
     *
     * 请求体示例：
     * {
     *   "username": "wangwu",
     *   "password": "123456",
     *   "name": "王五",
     *   "phone": "13800000002",
     *   "role": "EMPLOYEE"
     * }
     */
    @PostMapping("/employee")
    public Result<Void> save(@RequestBody Employee employee) {
        employeeService.save(employee);
        return Result.success("账号创建成功", null);
    }

    /**
     * 按编号查账号
     *
     * 请求示例：GET /admin/employee/3（要带 token，/admin/** 都被拦截器保护）
     * 返回：{ "code": 200, "msg": "操作成功", "data": { "id": 3, "username": "wangwu", ... } }
     *
     * 查不到时 data 为 null，而不是抛异常返回 500 —— 前端按 data 是否为空处理即可。
     * 注意：Service 层返回前已经抹掉了 password 哈希，不会跟着响应泄露出去。
     */
    @GetMapping("/employee/{id}")
    public Result<Employee> getById(@PathVariable Long id) {
        return Result.success(employeeService.getById(id));
    }

    /**
     * 按条件查账号列表（两个条件都可选）
     *
     * GET /admin/employees                     → 不传条件，查全部
     * GET /admin/employees?name=王              → 只按姓名模糊匹配
     * GET /admin/employees?status=0            → 只按状态等值匹配（0 禁用 / 1 启用）
     * GET /admin/employees?name=王&status=1    → 两个条件同时生效
     *
     * 注意 @RequestParam(required = false)：
     *   required 默认是 true，不传参数 Spring 会直接返回 400；
     *   这里两个参数都必须设成 false，才能做到「不传就不按它过滤」。
     * 返回值同样是 Result<List<Employee>>，Service 已把 password 哈希抹掉。
     */
    @GetMapping("/employees")
    public Result<List<Employee>> list(
            @RequestParam(required = false) String name,
            @RequestParam(required = false) Integer status) {
        return Result.success(employeeService.list(name, status));
    }

    /**
     * 批量停用账号
     *
     * 请求示例（要带 token）：
     *   PUT /admin/employees/disable
     *   Content-Type: application/json
     *   [4, 5]
     *
     * 请求体是账号 id 的数组；空数组、非正整数、超过 100 条、停用当前登录账号，
     * 都会在 Service 里按业务规则拦下并返回 400。
     * 返回的 data.updatedCount 是实际被更新的行数（已经停用的账号不再计数，
     * 同一批 id 重复调用第二次会返回 0）。
     */
    @PutMapping("/employees/disable")
    public Result<BatchDisableVO> disable(@RequestBody List<Long> ids) {
        return Result.success("批量停用成功", employeeService.disable(ids));
    }
}
