package com.mall.points.account.service;

import com.mall.points.account.entity.PointsAccount;
import com.mall.points.account.entity.PointsLedger;
import com.mall.points.account.repository.PointsAccountRepository;
import com.mall.points.account.repository.PointsLedgerRepository;
import com.mall.points.common.enums.ErrorCode;
import com.mall.points.common.enums.PointsType;
import com.mall.points.common.enums.TransactionStatus;
import com.mall.points.common.exception.PointsException;
import com.mall.points.common.util.AmountUtils;
import com.mall.points.common.util.IdGenerator;
import com.mall.points.common.util.SnowflakeIdGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@RequiredArgsConstructor
public class PointsAccumulateService {

    private final PointsAccountRepository accountRepository;
    private final PointsLedgerRepository ledgerRepository;
    private final AccountService accountService;
    private final IdGenerator idGenerator = SnowflakeIdGenerator.getInstance();

    public PointsLedger accumulate(String userId, String merchantId, String merchantType,
                                   BigDecimal orderAmount, PointsType pointsType, String orderNo,
                                   double earnRate, String requestId) {
        if (ledgerRepository.existsByRequestId(requestId)) {
            log.warn("重复的积分累计请求, requestId={}", requestId);
            return ledgerRepository.findByRequestId(requestId).orElse(null);
        }
        PointsAccount account = accountService.getActiveAccount(userId);
        long points = AmountUtils.calculateEarnPoints(orderAmount, earnRate);
        AmountUtils.checkPointsRange(points);
        PointsLedger ledger = PointsLedger.builder()
                .id(idGenerator.nextId())
                .ledgerNo("PL" + idGenerator.nextIdString())
                .accountId(account.getId())
                .userId(userId)
                .merchantId(merchantId)
                .merchantType(merchantType)
                .pointsType(pointsType)
                .points(points)
                .balanceAfter(account.getAvailablePoints() + points)
                .status(TransactionStatus.SUCCESS)
                .orderNo(orderNo)
                .orderAmount(orderAmount)
                .requestId(requestId)
                .createTime(LocalDateTime.now())
                .updateTime(LocalDateTime.now())
                .build();
        account.setTotalPoints(account.getTotalPoints() + points);
        account.setAvailablePoints(account.getAvailablePoints() + points);
        account.setUpdateTime(LocalDateTime.now());
        int updated = accountRepository.updateWithVersion(account);
        if (updated == 0) {
            throw new PointsException(ErrorCode.OPTIMISTIC_LOCK_FAIL, "账户更新冲突");
        }
        ledgerRepository.save(ledger);
        log.info("积分累计成功, userId={}, merchant={}, points={}, orderNo={}",
                userId, merchantId, points, orderNo);
        return ledger;
    }

    public PointsLedger giftPoints(String userId, long points, String reason, String requestId) {
        if (ledgerRepository.existsByRequestId(requestId)) {
            log.warn("重复的积分赠送请求, requestId={}", requestId);
            return ledgerRepository.findByRequestId(requestId).orElse(null);
        }
        AmountUtils.checkPointsRange(points);
        PointsAccount account = accountService.getActiveAccount(userId);
        PointsLedger ledger = PointsLedger.builder()
                .id(idGenerator.nextId())
                .ledgerNo("PL" + idGenerator.nextIdString())
                .accountId(account.getId())
                .userId(userId)
                .pointsType(PointsType.GIFT)
                .points(points)
                .balanceAfter(account.getAvailablePoints() + points)
                .status(TransactionStatus.SUCCESS)
                .remark(reason)
                .requestId(requestId)
                .createTime(LocalDateTime.now())
                .updateTime(LocalDateTime.now())
                .build();
        account.setTotalPoints(account.getTotalPoints() + points);
        account.setAvailablePoints(account.getAvailablePoints() + points);
        account.setUpdateTime(LocalDateTime.now());
        accountRepository.updateWithVersion(account);
        ledgerRepository.save(ledger);
        log.info("积分赠送成功, userId={}, points={}, reason={}", userId, points, reason);
        return ledger;
    }
}
