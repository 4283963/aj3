package com.mall.points.rules.engine;

import com.mall.points.rules.entity.CrossMerchantRule;
import com.mall.points.rules.entity.SettlementRule;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public class RuleRepository {

    private final ConcurrentHashMap<Long, SettlementRule> settlementRules = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, CrossMerchantRule> crossMerchantRules = new ConcurrentHashMap<>();

    public SettlementRule saveSettlementRule(SettlementRule rule) {
        settlementRules.put(rule.getId(), rule);
        return rule;
    }

    public CrossMerchantRule saveCrossMerchantRule(CrossMerchantRule rule) {
        crossMerchantRules.put(rule.getId(), rule);
        return rule;
    }

    public List<SettlementRule> findAllSettlementRules() {
        return settlementRules.values().stream().toList();
    }

    public List<CrossMerchantRule> findAllCrossMerchantRules() {
        return crossMerchantRules.values().stream().toList();
    }

    public Optional<SettlementRule> findMatchingSettlementRule(String merchantId, String merchantType) {
        return settlementRules.values().stream()
                .filter(SettlementRule::isEffective)
                .filter(rule -> rule.matchesMerchant(merchantId, merchantType))
                .max(Comparator.comparingInt(r -> r.getPriority() != null ? r.getPriority() : 0));
    }

    public List<SettlementRule> findAllMatchingSettlementRules(String merchantId, String merchantType) {
        return settlementRules.values().stream()
                .filter(SettlementRule::isEffective)
                .filter(rule -> rule.matchesMerchant(merchantId, merchantType))
                .sorted(Comparator.comparingInt(r -> r.getPriority() != null ? r.getPriority() : 0))
                .toList();
    }

    public Optional<CrossMerchantRule> findMatchingCrossMerchantRule(String sourceType, String targetType) {
        return crossMerchantRules.values().stream()
                .filter(CrossMerchantRule::isEffective)
                .filter(rule -> rule.matches(sourceType, targetType))
                .findFirst();
    }

    public List<CrossMerchantRule> findBySourceMerchantType(String sourceType) {
        return crossMerchantRules.values().stream()
                .filter(CrossMerchantRule::isEffective)
                .filter(rule -> rule.getSourceMerchantType() == null
                        || rule.getSourceMerchantType().equals(sourceType)
                        || "ALL".equals(rule.getSourceMerchantType()))
                .toList();
    }

    public Optional<SettlementRule> findSettlementRuleById(Long id) {
        return Optional.ofNullable(settlementRules.get(id));
    }

    public Optional<CrossMerchantRule> findCrossMerchantRuleById(Long id) {
        return Optional.ofNullable(crossMerchantRules.get(id));
    }
}
