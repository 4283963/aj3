package com.mall.points.rules.service;

import com.mall.points.common.enums.MerchantType;
import com.mall.points.common.enums.PointsType;
import com.mall.points.common.util.AmountUtils;
import com.mall.points.rules.engine.RuleEngine;
import com.mall.points.rules.entity.CrossMerchantRule;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.util.List;

@Slf4j
@RequiredArgsConstructor
public class SettlementService {

    private final RuleEngine ruleEngine;

    public long calculateEarnPoints(String merchantId, String merchantType, BigDecimal orderAmount) {
        double earnRate = ruleEngine.resolveEarnRate(merchantId, merchantType);
        return AmountUtils.calculateEarnPoints(orderAmount, earnRate);
    }

    public BigDecimal calculateRedeemAmount(String merchantId, String merchantType, long points) {
        double redeemRate = ruleEngine.resolveRedeemRate(merchantId, merchantType);
        return AmountUtils.calculateRedeemAmount(points, redeemRate);
    }

    public long calculateCrossMerchantRedeem(String sourceType, String targetType, long points) {
        return ruleEngine.resolveCrossMerchantConversion(sourceType, targetType, points);
    }

    public boolean canCrossMerchantRedeem(String sourceType, String targetType) {
        return ruleEngine.isCrossMerchantSupported(sourceType, targetType);
    }

    public List<CrossMerchantRule> getAvailableCrossMerchantRules(String sourceType) {
        return ruleEngine.getAvailableCrossMerchantRules(sourceType);
    }

    public PointsType resolvePointsType(String merchantType) {
        MerchantType type = MerchantType.of(merchantType);
        if (type == null) {
            return PointsType.CONSUMPTION;
        }
        return switch (type) {
            case CINEMA -> PointsType.ACTIVITY;
            case PARKING -> PointsType.CONSUMPTION;
            default -> PointsType.CONSUMPTION;
        };
    }
}
