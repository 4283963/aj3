package com.mall.points.common.enums;

import lombok.Getter;

@Getter
public enum TransactionStatus {

    INIT(0, "初始化"),
    PROCESSING(1, "处理中"),
    SUCCESS(2, "成功"),
    FAIL(3, "失败"),
    CANCELLED(4, "已取消"),
    ROLLBACK(5, "已冲正");

    private final int code;
    private final String description;

    TransactionStatus(int code, String description) {
        this.code = code;
        this.description = description;
    }

    public boolean isFinal() {
        return this == SUCCESS || this == FAIL || this == CANCELLED || this == ROLLBACK;
    }
}
