package com.mall.points.account.service;

import com.mall.points.account.entity.PointsAccount;
import com.mall.points.account.entity.PointsLedger;
import com.mall.points.account.repository.PointsAccountRepository;
import com.mall.points.account.repository.PointsLedgerRepository;
import com.mall.points.common.enums.ErrorCode;
import com.mall.points.common.exception.PointsException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.List;

@Slf4j
@RequiredArgsConstructor
public class PointsBalanceService {

    private final PointsAccountRepository accountRepository;
    private final PointsLedgerRepository ledgerRepository;
    private final AccountService accountService;

    public PointsAccount getBalance(String userId) {
        return accountService.getActiveAccount(userId);
    }

    public long getAvailablePoints(String userId) {
        PointsAccount account = accountService.getActiveAccount(userId);
        return account.getAvailablePoints();
    }

    public long getTotalPoints(String userId) {
        PointsAccount account = accountService.getActiveAccount(userId);
        return account.getTotalPoints();
    }

    public List<PointsLedger> getTransactionHistory(String userId, int limit) {
        PointsAccount account = accountService.getActiveAccount(userId);
        List<PointsLedger> history = ledgerRepository.findByAccountId(account.getId());
        if (limit > 0 && history.size() > limit) {
            return history.subList(0, limit);
        }
        return history;
    }

    public List<PointsLedger> getTransactionHistoryByOrder(String orderNo) {
        return ledgerRepository.findByOrderNo(orderNo);
    }

    public PointsLedger getTransactionByRequestId(String requestId) {
        return ledgerRepository.findByRequestId(requestId)
                .orElseThrow(() -> new PointsException(ErrorCode.SYSTEM_ERROR, "流水不存在"));
    }
}
