package com.shiguang.takeout.common;

/**
 * 业务异常
 *
 * 用法：service 层发现业务规则不满足时，直接 throw new BusinessException(ResultCode.PASSWORD_ERROR)。
 * 不用写 try-catch —— 由 GlobalExceptionHandler 统一捕获并转成 Result.error(resultCode, msg)。
 *
 * 为什么把 ResultCode 一起带出来？
 *   异常本身就是「业务失败」的事实，顺带把「失败原因属于哪一类」传出去，
 *   全局处理器就不用再猜，直接改成对应的 code。
 *
 * 好处：业务代码只关心「什么时候该拦」，不关心「怎么返回给前端」。
 */
public class BusinessException extends RuntimeException {

    /** 该异常对应的响应码，默认 400 参数/业务校验失败 */
    private final ResultCode resultCode;

    /** 只传提示语，code 默认 400 */
    public BusinessException(String message) {
        this(ResultCode.PARAM_ERROR, message);
    }

    /** 只传枚举，提示语用枚举里的默认值 */
    public BusinessException(ResultCode resultCode) {
        this(resultCode, resultCode.getMsg());
    }

    /** code + 自定义提示语 */
    public BusinessException(ResultCode resultCode, String message) {
        super(message);
        this.resultCode = resultCode;
    }

    public ResultCode getResultCode() {
        return resultCode;
    }
}
