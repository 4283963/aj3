package com.mall.points.rules.engine;

import com.mall.points.common.enums.ErrorCode;
import com.mall.points.common.enums.MerchantType;
import com.mall.points.common.exception.PointsException;
import com.mall.points.rules.entity.CrossMerchantRule;
import com.mall.points.rules.entity.SettlementRule;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Slf4j
@RequiredArgsConstructor
public class RuleEngine {

    private final RuleRepository ruleRepository;

    public double resolveEarnRate(String merchantId, String merchantType) {
        Optional<SettlementRule> rule = ruleRepository.findMatchingSettlementRule(merchantId, merchantType);
        if (rule.isPresent()) {
            SettlementRule r = rule.get();
            log.debug("匹配到清算规则, ruleCode={}, earnRate={}", r.getRuleCode(), r.getEarnRate());
            return r.getEarnRate();
        }
        MerchantType type = MerchantType.of(merchantType);
        if (type != null) {
            log.debug("使用默认商户类型倍率, type={}, earnRate={}", type, type.getEarnRate());
            return type.getEarnRate();
        }
        log.warn("未匹配到清算规则, 商户ID={}, 商户类型={}", merchantId, merchantType);
        return 1.0;
    }

    public double resolveRedeemRate(String merchantId, String merchantType) {
        Optional<SettlementRule> rule = ruleRepository.findMatchingSettlementRule(merchantId, merchantType);
        if (rule.isPresent()) {
            return rule.get().getRedeemRate();
        }
        MerchantType type = MerchantType.of(merchantType);
        if (type != null) {
            return type.getRedeemRate();
        }
        return 1.0;
    }

    public Long resolveSingleEarnLimit(String merchantId, String merchantType) {
        Optional<SettlementRule> rule = ruleRepository.findMatchingSettlementRule(merchantId, merchantType);
        return rule.map(SettlementRule::getSingleEarnLimit).orElse(null);
    }

    public Long resolveDailyEarnLimit(String merchantId, String merchantType) {
        Optional<SettlementRule> rule = ruleRepository.findMatchingSettlementRule(merchantId, merchantType);
        return rule.map(SettlementRule::getDailyEarnLimit).orElse(null);
    }

    public long resolveCrossMerchantConversion(String sourceType, String targetType, long points) {
        if (sourceType.equals(targetType)) {
            return points;
        }
        Optional<CrossMerchantRule> rule = ruleRepository.findMatchingCrossMerchantRule(sourceType, targetType);
        if (rule.isPresent()) {
            CrossMerchantRule r = rule.get();
            validateCrossMerchantPoints(r, points);
            long converted = r.convertPoints(points);
            log.info("跨店兑换计算, source={}, target={}, original={}, converted={}",
                    sourceType, targetType, points, converted);
            return converted;
        }
        throw new PointsException(ErrorCode.CROSS_MERCHANT_NOT_SUPPORTED,
                "从 " + sourceType + " 到 " + targetType);
    }

    public List<CrossMerchantRule> getAvailableCrossMerchantRules(String sourceType) {
        return ruleRepository.findBySourceMerchantType(sourceType);
    }

    public boolean isCrossMerchantSupported(String sourceType, String targetType) {
        if (sourceType.equals(targetType)) {
            return true;
        }
        return ruleRepository.findMatchingCrossMerchantRule(sourceType, targetType).isPresent();
    }

    private void validateCrossMerchantPoints(CrossMerchantRule rule, long points) {
        if (rule.getMinRedeemPoints() != null && points < rule.getMinRedeemPoints()) {
            throw new PointsException(ErrorCode.POINTS_NEGATIVE,
                    "兑换积分不足最小限额: " + rule.getMinRedeemPoints());
        }
        if (rule.getMaxRedeemPoints() != null && points > rule.getMaxRedeemPoints()) {
            throw new PointsException(ErrorCode.POINTS_EXCEED_LIMIT,
                    "兑换积分超出最大限额: " + rule.getMaxRedeemPoints());
        }
    }
}
