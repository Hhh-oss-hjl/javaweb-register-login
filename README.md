# 注册与登录功能 · 教学源码

一个**能直接跑起来**的最小示例，只保留注册和登录的完整链路：登录校验 → 密码哈希 → 令牌签发 → 令牌校验 → 身份传递。

去掉菜品、订单、购物车等业务代码，共 28 个 Java 文件，读完大约需要 2 小时。

---

## 一、这个包里有什么

```
注册登录教学源码/
├── README.md                    ← 你正在看的文件
├── api.http                     ← 42 条现成的测试请求，点一下就能发（含文末 D1～D5）
├── pom.xml                      ← Maven 依赖（Spring Boot 3.2.5 + MyBatis + JWT + BCrypt）
├── sql/auth.sql                 ← 建库建表 + 演示账号，执行一次即可
├── frontend/request.js          ← 前端 axios 封装：令牌怎么带上、401 怎么兜底
└── src/main/
    ├── java/com/shiguang/takeout/
    │   ├── AuthApplication.java          启动类
    │   ├── common/
    │   │   ├── Result.java               统一响应格式 {code, msg, data}
    │   │   ├── ResultCode.java           ★ 统一响应码枚举（200 / 400 / 4001 ...）
    │   │   ├── BusinessException.java    业务异常（自带 ResultCode）
    │   │   ├── GlobalExceptionHandler.java  全局异常处理
    │   │   ├── JwtUtil.java              ★ 令牌签发与校验（双密钥）
    │   │   └── BaseContext.java          ★ ThreadLocal 身份上下文
    │   ├── config/
    │   │   ├── WebMvcConfig.java         ★ 拦截器注册 + BCrypt Bean
    │   │   └── JacksonConfig.java        时间格式统一
    │   ├── interceptor/
    │   │   ├── AdminTokenInterceptor.java  ★ 管理端令牌校验
    │   │   └── UserTokenInterceptor.java   ★ 用户端令牌校验
    │   ├── entity/        Employee、User（两张表对应两个类）
    │   ├── dto/           AdminLoginDTO、UserLoginDTO、PasswordDTO（接收参数）
    │   ├── vo/            AdminLoginVO、UserLoginVO、BatchDisableVO（返回数据）
    │   ├── mapper/        EmployeeMapper、UserMapper（接口）
    │   ├── service/       ★ EmployeeService、UserAuthService（业务逻辑都在这）
    │   │                   SmsCodeService（练习 1：随机验证码的生成与校验）
    │   │                   LoginAttemptService（练习 2：失败计数与锁定）
    │   └── controller/    AdminAuthController、UserAuthController、EmployeeController
    └── resources/
        ├── application.yml            端口、数据库、JWT 密钥、验证码有效期、失败锁定策略
        └── mapper/*.xml               SQL 语句
```

带 ★ 的 8 个文件是核心，其余是配套。时间紧就只看这 8 个。

---

## 二、5 分钟跑起来

### 第 1 步：建库

用 Navicat、DataGrip 或命令行执行 `sql/auth.sql`：

```bash
mysql -uroot -p < sql/auth.sql
```

会创建一个独立数据库 `takeout_auth`，里面只有 `employee` 和 `user` 两张表，外加 3 个演示账号。

### 第 2 步：改配置（如果你本机的 MySQL 口令不是 123456）

打开 `src/main/resources/application.yml`，改这两行：

```yaml
username: root
password: "123456"
```

### 第 3 步：启动

用 IDEA 打开本目录（不是主项目），等 Maven 下载完依赖，运行 `AuthApplication`。

看到下面这行说明启动成功：

```
auth-demo started successfully
Base URL : http://localhost:8090
```

> 端口用的是 **8090**，故意避开常用的 8080/8088，不会和其他程序打架。

### 第 4 步：发请求

用 IDEA 打开 `api.http`，每条请求左边有个绿色箭头，点一下就能发。

也可以直接用 curl：

```bash
# 管理端登录
curl -X POST http://localhost:8090/admin/login \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"123456"}'
```

返回：

```json
{
  "code": 200,
  "msg": "登录成功",
  "data": {
    "token": "eyJhbGciOiJIUzI1NiJ9.eyJuYW1lIjoi6LaF57qn566h55CG5ZGYIiwiaWQiOjEsInR5cGUiOiJhZG1pbiIsInVzZXJuYW1lIjoiYWRtaW4iLCJpYXQiOjE3OTU2MjI1OTYsImV4cCI6MTc5NjIyNzM5Nn0.YbrP0DvUMWtCqRiurA69Z3B9mTmHY9a6CUhISSxXVsM",
    "id": 1,
    "username": "admin",
    "name": "超级管理员",
    "role": "ADMIN"
  }
}
```

把 `token` 那串复制出来，粘到 `api.http` 顶部的 `@adminToken` 后面，就能测试需要登录的接口了。

### 条件列表查询：两个参数都可选

`GET /admin/employees` 支持两个可选参数，**不传就是不过滤**，四种组合都能正确工作：

| 请求 | 结果 |
|---|---|
| `/admin/employees` | 查全部 |
| `/admin/employees?name=王` | 姓名模糊匹配（`like concat('%', ?, '%')`） |
| `/admin/employees?status=0` | 状态等值匹配（0 停用 / 1 启用） |
| `/admin/employees?name=王&status=1` | 两个条件同时生效 |

实现要点只有两处：

```java
// Controller：required = false 是关键，默认 true 时不传参数会直接 400
@GetMapping("/employees")
public Result<List<Employee>> list(@RequestParam(required = false) String name,
                                   @RequestParam(required = false) Integer status) {
    return Result.success(employeeService.list(name, status));
}
```

```xml
<!-- XML：<where> 自动去掉多余的 and；<if> 让每个条件"传了才拼" -->
<select id="list" resultType="com.shiguang.takeout.entity.Employee">
    select * from employee
    <where>
        <if test="name != null and name != ''">
            and name like concat('%', #{name}, '%')
        </if>
        <if test="status != null">
            and status = #{status}
        </if>
    </where>
    order by id
</select>
```

返回值在 Service 里统一把 `password` 哈希抹掉了，和 `getById` 保持一致。
运行结果（四种组合的请求与返回）见 `docs/运行结果.md`。

### 批量停用：一次把多个账号停掉

`PUT /admin/employees/disable`，请求体是账号 id 的数组（JSON），例如 `[4, 5]`：

```java
// Controller：@RequestBody 把 JSON 数组直接绑成 List<Long>
@PutMapping("/employees/disable")
public Result<BatchDisableVO> disable(@RequestBody List<Long> ids) {
    return Result.success("批量停用成功", employeeService.disable(ids));
}
```

```xml
<!-- XML：<foreach> 只生成 in (?, ?) 中的参数位置，整批一条 UPDATE -->
<update id="disableByIds">
    update employee
    set status = 0, update_time = now()
    where status = 1
    <choose>
        <when test="ids != null and ids.size() > 0">
            and id in
            <foreach collection="ids" item="id" open="(" separator="," close=")">
                #{id}
            </foreach>
        </when>
        <otherwise>
            and 1 = 0
        </otherwise>
    </choose>
</update>
```

业务规则（全部在 `EmployeeService.disable` 里，按顺序校验）：

- id 列表不能为空、单批不超过 100 条；
- 每一项必须是正整数，重复 id 先去掉；
- 操作人（当前登录账号）必须仍存在且处于启用状态（被停用的管理员，旧令牌也不能再操作）；
- 不能停用当前登录的账号自己；
- 空列表会在 Service 被拒；XML 再用 `and 1 = 0` 兜底，避免拼出 `in ()`；
- `status` 在 SQL 里直接写死 0，不接受前端传值，避免「批量停用」被改成「批量启用」。

响应：`data.updatedCount` 是**实际更新行数**，不是传入的 id 数；已停用的、不存在的 id 不计数，同一批再调一次返回 0（幂等）。

### 响应码约定（统一响应版本）

所有接口统一返回 `{ "code": ..., "msg": "...", "data": ... }`，code 取值全部集中在 `common/ResultCode.java`，代码里不再出现魔法数字。

| code | 含义 | 典型场景 |
|---|---|---|
| 200 | 成功 | 登录成功、查询成功 |
| 400 | 参数不合法 | 用户名为空、手机号格式错误、请求体缺失 |
| 4001 | 账号或密码错误 | 密码错误、账号不存在（共用 4001，防账号枚举） |
| 4002 | 账号已停用 | status = 0 |
| 4003 | 验证码错误 | 用户端验证码不对 |
| 4005 | 账号被临时锁定 | 连续失败次数超限（练习 2 的登录锁） |
| 4009 | 数据重复 | 并发注册同一手机号（唯一索引兜底） |
| 401 | 未登录 / 令牌失效 | 不带 token 访问受保护接口 |
| 500 | 服务器内部错误 | 未预料异常 |

三条验收用例：

| 请求 | 期望返回 |
|---|---|
| `admin` / `123456` | `code = 200` |
| `admin` / `wrong` | `code = 4001` |
| 用户名为空 | `code = 400` |

`4001` 同时覆盖「密码错误」和「账号不存在」，两条提示语完全一样 —— 攻击者无法靠报错差异枚举出哪些账号真实存在。

---

## 三、推荐阅读顺序

不要按目录顺序读，跟着**一次登录的完整过程**走，一条线串下来：

| 顺序 | 文件 | 你要搞清楚的问题 |
|---|---|---|
| ① | `api.http` | 先跑通一次登录，看到 token 长什么样 |
| ② | `controller/AdminAuthController.java` | 请求进来后，第一站做了什么？（只有三行） |
| ③ | `service/EmployeeService.login()` | 四道关卡分别是什么？为什么要这个顺序？ |
| ④ | `mapper/EmployeeMapper.xml` | SQL 是怎么和 Java 方法对应上的？ |
| ⑤ | `EmployeeService.login()` 里的 `passwordEncoder.matches()` | 密码不是解密比对，那是什么？ |
| ⑥ | `common/JwtUtil.java` | 令牌是怎么生成出来的？为什么改不了？ |
| ⑦ | `interceptor/AdminTokenInterceptor.java` | 下次请求带着 token 来，服务器怎么认出你？ |
| ⑧ | `common/BaseContext.java` | 认出来之后，这个「你是谁」怎么传给 Service？ |
| ⑨ | `frontend/request.js` | 前端在这套机制里负责什么？ |

走完这 9 步，你就理解了整个认证链路。

---

## 四、七个必须搞懂的知识点

### 1. 密码永远不明文入库 —— 而且要加盐

看 `EmployeeService.save()` 里的这一行：

```java
employee.setPassword(passwordEncoder.encode(raw));
```

**动手验证**：库里现在有两个账号，密码都是 `123456`，但哈希完全不同：

```
admin   $2a$10$sYWRqiynSNyM.w9EYZMxqOBMDKKLMe6hlm5r.rXtT8XOAyH5okdG.
wangwu  $2a$10$6h0uif1Y3qYl4K6bZ3JtO.JEq3wCMvGTdWnaJneuwYs7B9Ow29d7G
```

同样的密码，两次结果不一样，因为 BCrypt 每次会生成**随机盐**（就是 `$2a$10$` 后面那 22 个字符）。

为什么要盐？如果不加盐，所有人的 `123456` 算出来都一样，攻击者只要提前算好一张「常见密码 → 哈希」的大表（彩虹表），拿到数据库就能批量反查。加了盐，每个人的哈希都不一样，彩虹表直接失效。

`$2a$10$` 这三个部分的意思：
- `2a` — 算法版本
- `10` — 强度，2 的 10 次方 = 1024 轮迭代，故意算得慢（每次约 50~100 毫秒）
- 后面 — 随机盐 + 密文

算得慢是优点：正常用户登录多等 50 毫秒没感觉，但攻击者想暴力破解，每秒只能试十几次，成本高到不可行。

### 2. 哈希是单向的，`matches` 不是解密

```java
boolean ok = passwordEncoder.matches("123456", "$2a$10$sYWRqiyn...");
```

`matches` 内部做的事：从哈希里取出盐 → 用同样的盐把 `123456` 再算一遍 → 比较结果是否一致。

所以「找回密码」功能只能让你**重置**密码，不可能「查出原密码」—— 服务器自己也不知道。

### 3. 登录失败的提示必须统一

```java
if (employee == null) {
    throw new BusinessException("账号或密码错误");     // 账号不存在
}
if (!passwordEncoder.matches(dto.getPassword(), employee.getPassword())) {
    throw new BusinessException("账号或密码错误");     // 密码错了
}
```

两处报错**故意写成一样**。

如果分开写「账号不存在」和「密码错误」，攻击者拿一个字典批量试，就能靠报错差异筛出哪些账号是真实存在的（这叫**账号枚举**）。拿到有效账号列表之后，再针对性爆破密码，难度大大降低。

用 `api.http` 的第 2 条和第 3 条对比一下，返回完全相同。

### 4. JWT 的载荷是「编码」不是「加密」

把登录返回的 token 中间那段（两个 `.` 之间的部分）复制出来，粘到 [jwt.io](https://jwt.io) 或者随便找个 Base64 解码网站，你会直接看到：

```json
{
  "name": "超级管理员",
  "id": 1,
  "type": "admin",
  "username": "admin",
  "iat": 1795622596,
  "exp": 1796227396
}
```

**任何人都能看见内容**。所以：

- ✅ 可以放：用户 id、用户名、角色
- ❌ 绝不能放：密码、身份证号、手机号等敏感信息

那它靠什么防篡改？靠第三段的**签名**。签名是用服务器密钥对前两段算出来的，改了任何一个字符，签名就对不上。

密钥只在服务器手里，客户端拿不到，所以改不了。

### 5. 双密钥隔离：管理端令牌进不了用户端

项目里配了两把密钥：

```yaml
admin-secret: shiguang-takeout-admin-secret-key-2026-please-change-me
user-secret:  shiguang-takeout-user-secret-key-2026-please-change-me
```

管理端令牌用 `admin-secret` 签名，用户端令牌用 `user-secret` 签名。

`AdminTokenInterceptor` 只认 `admin-secret` 签的，`UserTokenInterceptor` 只认 `user-secret` 签的。

**动手验证**：拿用户端令牌去调 `/admin/info`（`api.http` 第 7 条），返回 401。反过来也一样（第 17 条）。

这个隔离靠的是密码学，不是「判断一下 type 字段」—— 后者只要有人能改载荷就能绕过。

### 6. 拦截器 + ThreadLocal：身份怎么传到 Service

令牌验过之后，id 存在 `BaseContext` 里：

```java
// 拦截器里写
BaseContext.setCurrentId(((Number) claims.get("id")).longValue());

// Service 里读，不用任何参数
Long userId = BaseContext.getCurrentId();
```

这样 Controller → Service → Mapper 整条链路都不用把 id 当参数传，也就不会出现「某层漏传了 id，结果查到了别人的数据」。

`BaseContext` 底层是 `ThreadLocal`：**每个线程一份独立副本**，A 线程写的 B 线程看不到，天然线程安全。

**但必须在请求结束时清理**：

```java
@Override
public void afterCompletion(...) {
    BaseContext.clear();   // ← 这一行不能省
}
```

原因：Tomcat 用线程池复用线程。线程处理完 A 用户的请求，会接着处理 B 用户的请求。如果不清理，B 就可能读到 A 的 id —— 这是最隐蔽的越权漏洞，平时测不出来，一上量就出事。

### 7. 唯一索引是注册的最后一道闸

`UserAuthService.login()` 里先查后插：

```java
User user = userMapper.getByPhone(dto.getPhone());
if (user == null) {
    userMapper.insert(user);   // 查不到就插入
}
```

看起来没问题，但两个请求**同时**到达时会怎样？

```
T1  A: getByPhone → null
T1  B: getByPhone → null      ← 都查不到
T2  A: INSERT → id=101
T2  B: INSERT → id=102        ← 都插进去了
```

结果：同一个手机号两条记录，这个人的订单、地址、购物车全部割裂。

解决办法是在数据库上加唯一索引：

```sql
UNIQUE KEY uk_user_phone (phone)
```

这样第二条 `INSERT` 会被数据库直接拒绝，抛出 `DuplicateKeyException`，由 `GlobalExceptionHandler` 接住，返回「该手机号已注册」。

**记住这句话**：应用层查重是「尽量不发生」，数据库唯一索引是「一定不发生」。并发安全必须由数据库兜底。

---

## 五、动手练习（由易到难）

### 练习 1：把验证码改成真的随机 ✅ 已完成
现在 `sendCode()` 固定返回 `123456`。改成生成 6 位随机数，并且不再把验证码返回给前端（打印到控制台代替发短信）。

提示：`String.format("%06d", new Random().nextInt(1000000))`

**实现说明**（新增 `service/SmsCodeService.java`）：

| 改造点 | 改造前 | 改造后 |
|---|---|---|
| 验证码来源 | `application.yml` 里的 `demo-sms-code: "123456"` | `SecureRandom` 生成的 6 位随机数，每次不同 |
| 服务端是否保存 | 不保存，直接和配置值比对 | 按手机号存进 `ConcurrentHashMap`，5 分钟有效期 |
| 是否返回前端 | 响应体里带 `{"code":"123456"}` | 只回「验证码已发送」，验证码只打印在服务端控制台 |
| 是否可重复使用 | 可以，永远有效 | 一次性，校验通过立即作废 |

日志形如：`【模拟短信】手机号 13800001111 收到的验证码是 047261（5 分钟内有效，不会返回给前端）`。

### 练习 2：加登录失败次数限制 ✅ 已完成
现在可以无限次试密码。加一个限制：同一账号 5 分钟内失败 5 次就锁定。

提示：用 `ConcurrentHashMap<String, Integer>` 存失败次数，成功登录后清零。

**实现说明**（新增 `service/LoginAttemptService.java`，管理端 `EmployeeService.login()` 与用户端 `UserAuthService.login()` 都已接入）：

- 计数键：管理端 `admin:账号`、用户端 `user:手机号`，两端各算各的，互不影响；
- 窗口：从**第一次失败**开始算 5 分钟，窗口内攒够 5 次才锁定，过了窗口计数自动清零；
- 锁定：5 分钟，锁定期内**连密码都不比对**，直接返回「账号已锁定，请 XXX 秒后再试」；
- 清零：登录成功后计数清零，避免「昨天错 2 次 + 今天错 3 次」被误锁；
- 并发安全：计数放在 `ConcurrentHashMap` 的 `compute()` 里，多线程同时失败也不会丢更新；
- 不泄露账号是否存在：「账号不存在」和「密码错误」都走同一个 `fail()` 出口，报错文案（含剩余次数）完全一致。

可配置项（`application.yml`）：

```yaml
takeout:
  login-limit:
    max-fail-count: 5     # 连续失败几次锁定
    window: 300000        # 计数窗口 5 分钟
    lock: 300000          # 锁定时长 5 分钟
```

### 练习 3：加一个用户端退出登录
写 `POST /user/logout`。

想一想：JWT 方案下服务端能做什么？如果要求「点了退出，旧令牌立刻失效」，需要引入什么？

### 练习 4：让改密码后旧令牌立即失效
现在的实现改完密码，旧令牌在 7 天内依然能用。

提示：可以在 `employee` 表加一个 `token_version` 字段，签发时写进载荷，校验时比对。或者用 Redis 存一个「最后修改密码时间」。

### 练习 5：制造一次 ThreadLocal 泄漏
把 `afterCompletion` 里的 `BaseContext.clear()` 注释掉，然后用两个不同账号快速交替请求 `/admin/info`，观察会不会拿到别人的信息。

提示：单机单线程测不出来，需要用 JMeter 或 `ab` 压一下才能复现。

---

## 六、常见问题

**Q：启动报 `Port 8090 was already in use`**
改 `application.yml` 里的 `server.port`，换一个没被占用的端口。

**Q：启动报 `Communications link failure`**
MySQL 没启动，或者 `application.yml` 里的账号密码不对。

**Q：启动报 `Unknown database 'takeout_auth'`**
`sql/auth.sql` 还没执行。注意脚本第一行会 `DROP DATABASE`，重复执行会清空数据。

**Q：`WeakKeyException: The specified key byte array is 32 bits which is not secure enough`**
JWT 密钥太短了。HS256 要求至少 32 字节，把 `application.yml` 里的密钥改长一点。

**Q：为什么连续两次登录，返回的 token 一模一样？**
因为 JWT 里没有随机数。如果载荷完全相同、签发时间在同一秒内、密钥也一样，算出来的签名必然相同。这是正常现象，不影响使用。

**Q：`api.http` 里的 token 怎么获取？**
先点第 1 条「管理端登录」，从返回结果里复制 `token` 字段（很长的一串，以 `eyJ` 开头），粘到文件顶部的 `@adminToken =` 后面。

**Q：返回的中文是乱码**
确认数据库字符集是 `utf8mb4`，`sql/auth.sql` 里已经指定了。用命令行导入时加上 `--default-character-set=utf8mb4`。

---

## 七、和完整项目的关系

这个包是从一个完整的外卖平台项目里**剥离**出来的，代码逻辑与主项目完全一致，只是删掉了认证之外的部分：

| 删掉了什么 | 为什么删 |
|---|---|
| 分类、菜品、套餐、订单、购物车 | 与认证无关，会分散注意力 |
| 员工分页查询、删除账号 | 属于「账号管理」，不是「注册登录」 |
| 图片上传与静态资源映射 | 与认证无关 |
| 前端 Vue 页面 | 只保留了最关键的 `request.js`，页面代码对理解原理帮助不大 |

保留下来的每个类，都可以在主项目里找到同名同内容的文件。

---

## 八、一句话总结

> 认证的本质，是一次可信的委托：你证明一次身份，服务器给你一张带签名的凭证；之后它不必记住你，却始终能认出你。

如果只能记住一件事，请记住：**密码用 BCrypt 加盐哈希、令牌用密钥签名、每次请求都由拦截器验签，这三件事构成了登录的全部骨架。**

---

## 九、第二十五次作业交付：D1～D5 与可执行 jar

### 1. 打包与独立启动

在项目根目录执行：

```bash
mvn clean package
java -jar target/auth-demo.jar --server.port=8081
```

`pom.xml` 已配置 `spring-boot-maven-plugin`，`package` 阶段会把依赖一起打进可执行 jar（`target/auth-demo.jar`），不需要再依赖 IDEA 运行。`--server.port=8081` 用来避开 IDEA 中正在占用 8090 的 `AuthApplication`；也可以直接使用 8090（本次 IDEA HTTP Client 截图使用的端口），只要与 `api.http` 的 `@host` 一致。本次实测的完整过程（含 D1～D5 的 IntelliJ IDEA HTTP Client 截图）见 [第二十五次作业验收](docs/第二十五次作业验收.md)。

### 2. 五条交付用例

`api.http` 末尾新增 **D1～D5**，其中 3 条正常路径、2 条异常路径：

| 用例 | 请求 | 实际结果 |
|---|---|---|
| D1 正常：按编号查账号 | `GET /admin/employee/4` | `code=200`，`data.username=wangwu`，`password=null` |
| D2 正常：列表组合条件 | `GET /admin/employees?name=王&status=1` | `code=200`，返回 1 条 wangwu |
| D3 正常：批量停用 | `PUT /admin/employees/disable`，请求体 `[2, 4]` | `code=200`，`data.updatedCount=2` |
| D4 异常：批量停用空数组 | `PUT /admin/employees/disable`，请求体 `[]` | `code=400`，`msg=请选择要停用的账号` |
| D5 异常：编号不存在 | `GET /admin/employee/999` | `code=200`，`data=null`（不是 404/500） |

> 参考作业的演示数据是 `id=3 → wangwu`、批量停用 `[4, 5]`；本仓库初始化数据中 `id=3` 是已停用账号，`wangwu` 是后来新增的 `id=4`。因此 D1/D3 做了等价的编号适配，接口行为一致。本项目沿用 `data.updatedCount` 返回实际更新行数。
>
> D1～D3 的前置条件：先完成登录并把 `data.token` 填到 `@adminToken`，且 `id=2`、`id=4` 的 `status` 都为 1。测试完成后应把这两条记录恢复为启用状态。
