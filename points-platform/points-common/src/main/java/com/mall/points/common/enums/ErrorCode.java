package com.mall.points.common.enums;

import lombok.Getter;

@Getter
public enum ErrorCode {

    ACCOUNT_NOT_FOUND(1001, "积分账户不存在"),
    ACCOUNT_FROZEN(1002, "积分账户已冻结"),
    ACCOUNT_CLOSED(1003, "积分账户已销户"),
    ACCOUNT_DUPLICATE(1004, "积分账户已存在"),

    INSUFFICIENT_POINTS(2001, "积分余额不足"),
    POINTS_EXCEED_LIMIT(2002, "积分扣减超过单笔限额"),
    POINTS_NEGATIVE(2003, "积分数量不能为负"),

    MERCHANT_NOT_FOUND(3001, "商户不存在"),
    MERCHANT_RULE_NOT_FOUND(3002, "商户清算规则未配置"),
    CROSS_MERCHANT_NOT_SUPPORTED(3003, "跨店兑换不支持该商户类型"),

    LOCK_ACQUIRE_FAIL(4001, "获取分布式锁失败"),
    LOCK_TIMEOUT(4002, "分布式锁超时"),
    IDEMPOTENT_CONFLICT(4003, "幂等校验冲突，请求重复"),
    OPTIMISTIC_LOCK_FAIL(4004, "乐观锁更新失败，请重试"),

    RULE_CONDITION_NOT_MATCH(5001, "规则条件不匹配"),
    RULE_EXPIRED(5002, "规则已过期"),

    SYSTEM_ERROR(9999, "系统内部错误");

    private final int code;
    private final String message;

    ErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }
}
