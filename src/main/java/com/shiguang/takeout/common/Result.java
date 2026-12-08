package com.shiguang.takeout.common;

import lombok.Data;

import java.io.Serializable;

/**
 * 统一响应结果
 *
 * 所有接口都返回这个结构：{ code, msg, data }
 *
 *   code = 200   成功，data 里放业务数据
 *   code = 400   参数不合法（空用户名、手机号格式错误、请求体缺失）
 *   code = 4001  账号或密码错误
 *   code = 401   未登录 / 令牌失效，前端据此跳回登录页
 *   code = 500   服务器内部错误
 *
 * 具体取值见 {@link ResultCode}，这里不写死数字。
 *
 * 为什么统一？前端只需要判断一个 code 字段，不用为每个接口写一套错误处理。
 */
@Data
public class Result<T> implements Serializable {

    private Integer code;
    private String msg;
    private T data;

    public static <T> Result<T> success() {
        return success(ResultCode.SUCCESS.getMsg(), null);
    }

    public static <T> Result<T> success(T data) {
        return success(ResultCode.SUCCESS.getMsg(), data);
    }

    public static <T> Result<T> success(String msg, T data) {
        Result<T> r = new Result<>();
        r.code = ResultCode.SUCCESS.getCode();
        r.msg = msg;
        r.data = data;
        return r;
    }

    /** 用枚举里的默认提示语返回失败 */
    public static <T> Result<T> error(ResultCode resultCode) {
        return error(resultCode, resultCode.getMsg());
    }

    /** 用枚举里的 code + 自定义提示语返回失败 */
    public static <T> Result<T> error(ResultCode resultCode, String msg) {
        Result<T> r = new Result<>();
        r.code = resultCode.getCode();
        r.msg = msg;
        return r;
    }
}
