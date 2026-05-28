package com.mall.points.deduction.engine;

import com.mall.points.account.entity.PointsAccount;
import com.mall.points.account.entity.PointsLedger;
import com.mall.points.account.repository.PointsAccountRepository;
import com.mall.points.account.repository.PointsLedgerRepository;
import com.mall.points.common.Constants;
import com.mall.points.common.enums.ErrorCode;
import com.mall.points.common.enums.PointsType;
import com.mall.points.common.enums.TransactionStatus;
import com.mall.points.common.exception.PointsException;
import com.mall.points.common.util.AmountUtils;
import com.mall.points.common.util.IdGenerator;
import com.mall.points.common.util.SnowflakeIdGenerator;
import com.mall.points.deduction.lock.DistributedLockManager;
import com.mall.points.deduction.strategy.DeductionStrategy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@RequiredArgsConstructor
public class DeductionEngine {

    private final PointsAccountRepository accountRepository;
    private final PointsLedgerRepository ledgerRepository;
    private final DistributedLockManager lockManager;
    private final ConcurrentHashMap<String, DeductionStrategy> strategyRegistry = new ConcurrentHashMap<>();
    private final IdGenerator idGenerator = SnowflakeIdGenerator.getInstance();

    public void registerStrategy(DeductionStrategy strategy) {
        strategyRegistry.put(strategy.getName(), strategy);
        log.info("注册扣减策略: {}", strategy.getName());
    }

    public DeductionResult deduct(String userId, String merchantId, String merchantType,
                                  long points, PointsType pointsType, String orderNo,
                                  String requestId, String strategyName) {
        AmountUtils.checkPointsRange(points);
        if (ledgerRepository.existsByRequestId(requestId)) {
            log.info("幂等命中: requestId={}, 跳过扣减", requestId);
            PointsLedger existing = ledgerRepository.findByRequestId(requestId).orElse(null);
            return DeductionResult.success(existing, true);
        }
        String lockKey = "account:" + userId;
        return lockManager.executeWithLock(lockKey, Constants.LOCK_EXPIRE_SECONDS * 1000L, () -> {
            PointsAccount account = accountRepository.findByUserId(userId)
                    .orElseThrow(() -> new PointsException(ErrorCode.ACCOUNT_NOT_FOUND, userId));
            validateAccountStatus(account);
            DeductionStrategy strategy = resolveStrategy(strategyName);
            long actualDeduction = strategy.calculateDeduction(
                    account.getAvailablePoints(), points, null);
            PointsLedger ledger = createDeductionLedger(account, merchantId, merchantType,
                    actualDeduction, pointsType, orderNo, requestId);
            account.setAvailablePoints(account.getAvailablePoints() - actualDeduction);
            account.setUpdateTime(LocalDateTime.now());
            int updated = accountRepository.updateWithVersion(account);
            if (updated == 0) {
                throw new PointsException(ErrorCode.OPTIMISTIC_LOCK_FAIL, "账户版本冲突");
            }
            ledgerRepository.save(ledger);
            log.info("积分扣减成功, userId={}, points={}, actual={}, orderNo={}",
                    userId, points, actualDeduction, orderNo);
            return DeductionResult.success(ledger, false);
        });
    }

    public DeductionResult deductWithCrossMerchant(String userId, String sourceType,
                                                    String targetMerchantId, String targetType,
                                                    long points, String orderNo, String requestId,
                                                    long convertedPoints) {
        AmountUtils.checkPointsRange(points);
        if (ledgerRepository.existsByRequestId(requestId)) {
            log.info("幂等命中(跨店): requestId={}", requestId);
            PointsLedger existing = ledgerRepository.findByRequestId(requestId).orElse(null);
            return DeductionResult.success(existing, true);
        }
        String lockKey = "account:" + userId;
        return lockManager.executeWithLock(lockKey, Constants.LOCK_EXPIRE_SECONDS * 1000L, () -> {
            PointsAccount account = accountRepository.findByUserId(userId)
                    .orElseThrow(() -> new PointsException(ErrorCode.ACCOUNT_NOT_FOUND, userId));
            validateAccountStatus(account);
            if (!account.hasEnoughPoints(points)) {
                throw new PointsException(ErrorCode.INSUFFICIENT_POINTS,
                        "可用: " + account.getAvailablePoints() + ", 请求: " + points);
            }
            PointsLedger ledger = PointsLedger.builder()
                    .id(idGenerator.nextId())
                    .ledgerNo("PL" + idGenerator.nextIdString())
                    .accountId(account.getId())
                    .userId(userId)
                    .merchantId(targetMerchantId)
                    .merchantType(targetType)
                    .pointsType(PointsType.REFUND)
                    .points(points)
                    .balanceAfter(account.getAvailablePoints() - points)
                    .status(TransactionStatus.SUCCESS)
                    .orderNo(orderNo)
                    .remark("跨店兑换: " + sourceType + " -> " + targetType
                            + ", 原积分: " + points + ", 兑换后: " + convertedPoints)
                    .requestId(requestId)
                    .createTime(LocalDateTime.now())
                    .updateTime(LocalDateTime.now())
                    .build();
            account.setAvailablePoints(account.getAvailablePoints() - points);
            account.setUpdateTime(LocalDateTime.now());
            accountRepository.updateWithVersion(account);
            ledgerRepository.save(ledger);
            log.info("跨店扣减成功, userId={}, source={}, target={}, points={}, converted={}",
                    userId, sourceType, targetType, points, convertedPoints);
            return DeductionResult.success(ledger, false);
        });
    }

    public DeductionResult rollback(String requestId, String reason) {
        PointsLedger original = ledgerRepository.findByRequestId(requestId)
                .orElseThrow(() -> new PointsException(ErrorCode.SYSTEM_ERROR, "原始流水不存在"));
        String userId = original.getUserId();
        String rollbackRequestId = "RB_" + requestId;
        if (ledgerRepository.existsByRequestId(rollbackRequestId)) {
            log.info("冲正幂等命中: rollbackRequestId={}", rollbackRequestId);
            PointsLedger existing = ledgerRepository.findByRequestId(rollbackRequestId).orElse(null);
            return DeductionResult.success(existing, true);
        }
        String lockKey = "account:" + userId;
        return lockManager.executeWithLock(lockKey, Constants.LOCK_EXPIRE_SECONDS * 1000L, () -> {
            PointsAccount account = accountRepository.findByUserId(userId)
                    .orElseThrow(() -> new PointsException(ErrorCode.ACCOUNT_NOT_FOUND, userId));
            long rollbackPoints = original.getPoints();
            PointsLedger rollbackLedger = PointsLedger.builder()
                    .id(idGenerator.nextId())
                    .ledgerNo("PL" + idGenerator.nextIdString())
                    .accountId(account.getId())
                    .userId(userId)
                    .merchantId(original.getMerchantId())
                    .merchantType(original.getMerchantType())
                    .pointsType(PointsType.REFUND)
                    .points(rollbackPoints)
                    .balanceAfter(account.getAvailablePoints() + rollbackPoints)
                    .status(TransactionStatus.ROLLBACK)
                    .remark("冲正: " + reason + ", 原流水: " + original.getLedgerNo())
                    .requestId(rollbackRequestId)
                    .createTime(LocalDateTime.now())
                    .updateTime(LocalDateTime.now())
                    .build();
            account.setAvailablePoints(account.getAvailablePoints() + rollbackPoints);
            account.setUpdateTime(LocalDateTime.now());
            accountRepository.updateWithVersion(account);
            ledgerRepository.save(rollbackLedger);
            original.setStatus(TransactionStatus.ROLLBACK);
            original.setUpdateTime(LocalDateTime.now());
            ledgerRepository.save(original);
            log.info("积分冲正成功, userId={}, rollbackPoints={}, reason={}",
                    userId, rollbackPoints, reason);
            return DeductionResult.success(rollbackLedger, false);
        });
    }

    private DeductionStrategy resolveStrategy(String strategyName) {
        if (strategyName == null || strategyName.isEmpty()) {
            return strategyRegistry.get("DIRECT");
        }
        DeductionStrategy strategy = strategyRegistry.get(strategyName);
        if (strategy == null) {
            throw new PointsException(ErrorCode.RULE_CONDITION_NOT_MATCH,
                    "未找到扣减策略: " + strategyName);
        }
        return strategy;
    }

    private void validateAccountStatus(PointsAccount account) {
        if (account.isFrozen()) {
            throw new PointsException(ErrorCode.ACCOUNT_FROZEN, account.getUserId());
        }
        if (account.isClosed()) {
            throw new PointsException(ErrorCode.ACCOUNT_CLOSED, account.getUserId());
        }
    }

    private PointsLedger createDeductionLedger(PointsAccount account, String merchantId,
                                                String merchantType, long points,
                                                PointsType pointsType, String orderNo,
                                                String requestId) {
        return PointsLedger.builder()
                .id(idGenerator.nextId())
                .ledgerNo("PL" + idGenerator.nextIdString())
                .accountId(account.getId())
                .userId(account.getUserId())
                .merchantId(merchantId)
                .merchantType(merchantType)
                .pointsType(pointsType)
                .points(points)
                .balanceAfter(account.getAvailablePoints() - points)
                .status(TransactionStatus.SUCCESS)
                .orderNo(orderNo)
                .requestId(requestId)
                .createTime(LocalDateTime.now())
                .updateTime(LocalDateTime.now())
                .build();
    }
}
