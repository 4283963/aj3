package com.mall.points.rules.entity;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class CrossMerchantRule {

    private Long id;

    private String ruleCode;

    private String sourceMerchantType;

    private String targetMerchantType;

    private double conversionRate;

    private Integer maxRedeemPerDay;

    private Long minRedeemPoints;

    private Long maxRedeemPoints;

    private Integer status;

    private LocalDateTime effectiveFrom;

    private LocalDateTime effectiveTo;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    public boolean isEffective() {
        if (status == null || status != 1) {
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        if (effectiveFrom != null && now.isBefore(effectiveFrom)) {
            return false;
        }
        return effectiveTo == null || !now.isAfter(effectiveTo);
    }

    public boolean matches(String sourceType, String targetType) {
        boolean sourceMatch = sourceMerchantType == null
                || sourceMerchantType.equals(sourceType)
                || "ALL".equals(sourceMerchantType);
        boolean targetMatch = targetMerchantType == null
                || targetMerchantType.equals(targetType)
                || "ALL".equals(targetMerchantType);
        return sourceMatch && targetMatch;
    }

    public long convertPoints(long points) {
        return Math.round(points * conversionRate);
    }
}
