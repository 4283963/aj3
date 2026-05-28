package com.mall.points.common.enums;

import lombok.Getter;

@Getter
public enum MerchantType {

    SUPERMARKET("超市", 1, 1),
    RESTAURANT("餐饮", 1, 1),
    CINEMA("影院", 2, 1),
    DEPARTMENT_STORE("百货", 1, 1),
    PARKING("停车", 0.5, 1);

    private final String description;

    private final double earnRate;

    private final double redeemRate;

    MerchantType(String description, double earnRate, double redeemRate) {
        this.description = description;
        this.earnRate = earnRate;
        this.redeemRate = redeemRate;
    }

    public static MerchantType of(String code) {
        if (code == null) {
            return null;
        }
        for (MerchantType type : values()) {
            if (type.name().equals(code) || type.getDescription().equals(code)) {
                return type;
            }
        }
        return null;
    }
}
