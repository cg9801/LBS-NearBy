package com.lbs.common;

/**
 * 业务异常：code 对齐文档 §5 的错误码表
 * 4001 已领取 / 4002 已抢光 / 4003 已下架 / 4004 不在领取时间 / 404 不存在 / 400 参数非法
 */
public class BizException extends RuntimeException {

    private final int code;

    public BizException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
