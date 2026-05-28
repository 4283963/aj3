package com.mall.points.common.enums;

import lombok.Getter;

@Getter
public enum PointsType {

    CONSUMPTION(1, "消费积分"),
    GIFT(2, "赠送积分"),
    ACTIVITY(3, "活动积分"),
    REFUND(4, "退款积分"),
    EXPIRE(5, "过期积分");

    private final int code;
    private final String description;

    PointsType(int code, String description) {
        this.code = code;
        this.description = description;
    }
}
