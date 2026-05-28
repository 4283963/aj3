package com.mall.points.rules.entity;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class SettlementRule {

    private Long id;

    private String ruleCode;

    private String ruleName;

    private String merchantId;

    private String merchantType;

    private double earnRate;

    private double redeemRate;

    private Long dailyEarnLimit;

    private Long singleEarnLimit;

    private Integer priority;

    private LocalDateTime effectiveFrom;

    private LocalDateTime effectiveTo;

    private Integer status;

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

    public boolean matchesMerchant(String merchantId, String merchantType) {
        if (this.merchantId != null && !this.merchantId.equals(merchantId)) {
            return false;
        }
        return this.merchantType == null || this.merchantType.equals(merchantType);
    }
}
