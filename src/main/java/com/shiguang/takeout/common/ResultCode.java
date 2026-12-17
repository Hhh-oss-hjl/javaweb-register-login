package com.shiguang.takeout.common;

/**
 * 统一响应码
 *
 * 全项目所有接口只返回这几种 code，前端不需要为每个接口写一套判断。
 *
 * 约定：
 *   200   成功
 *   400   参数不合法（字段为空、格式不对、请求体缺失）
 *   4001  账号或密码错误（管理端登录失败的统一提示）
 *   4002  账号已被停用
 *   4003  验证码不正确
 *   4005  账号被临时锁定（连续失败次数过多）
 *   4009  数据重复（唯一索引冲突）
 *   401   未登录 / 令牌失效，前端据此跳回登录页
 *   500   服务器内部错误
 *
 * 为什么用枚举而不是到处写魔法数字？
 *   1. 改一个地方，全项目生效，不会漏改；
 *   2. 代码/提示语成对出现，不会再出现「code 对了 msg 写错」；
 *   3. BusinessException 直接携带枚举，GlobalExceptionHandler 不用再判断类型。
 */
public enum ResultCode {

    /** 成功 */
    SUCCESS(200, "操作成功"),

    /** 参数不合法：空用户名、手机号格式错误、请求体缺失等 */
    PARAM_ERROR(400, "参数校验失败"),

    /** 未登录 / 令牌无效，前端收到后清理本地令牌并跳登录页 */
    UNAUTHORIZED(401, "登录已失效，请重新登录"),

    /** 账号或密码错误：账号不存在和密码错误共用，防止账号枚举 */
    PASSWORD_ERROR(4001, "账号或密码错误"),

    /** 账号存在且密码正确，但已被管理员停用 */
    ACCOUNT_DISABLED(4002, "该账号已被禁用，请联系管理员"),

    /** 短信/图形验证码不正确 */
    CODE_ERROR(4003, "验证码不正确"),

    /** 连续失败次数过多，账号被临时锁定（登录失败次数限制） */
    ACCOUNT_LOCKED(4005, "账号已锁定，请稍后再试"),

    /** 数据重复：唯一索引冲突（并发注册同一手机号） */
    DUPLICATE(4009, "数据已存在"),

    /** 兜底：任何没预料到的异常 */
    SYSTEM_ERROR(500, "服务器内部错误");

    private final int code;
    private final String msg;

    ResultCode(int code, String msg) {
        this.code = code;
        this.msg = msg;
    }

    public int getCode() {
        return code;
    }

    public String getMsg() {
        return msg;
    }
}
