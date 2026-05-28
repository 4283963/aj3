package com.mall.points.account.service;

import com.mall.points.account.entity.PointsAccount;
import com.mall.points.account.repository.PointsAccountRepository;
import com.mall.points.common.enums.ErrorCode;
import com.mall.points.common.exception.PointsException;
import com.mall.points.common.util.IdGenerator;
import com.mall.points.common.util.SnowflakeIdGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;

@Slf4j
@RequiredArgsConstructor
public class AccountService {

    private final PointsAccountRepository accountRepository;
    private final IdGenerator idGenerator = SnowflakeIdGenerator.getInstance();

    public PointsAccount openAccount(String userId) {
        if (accountRepository.existsByUserId(userId)) {
            throw new PointsException(ErrorCode.ACCOUNT_DUPLICATE, userId);
        }
        LocalDateTime now = LocalDateTime.now();
        PointsAccount account = PointsAccount.builder()
                .id(idGenerator.nextId())
                .accountNo("PA" + idGenerator.nextIdString())
                .userId(userId)
                .totalPoints(0L)
                .availablePoints(0L)
                .frozenPoints(0L)
                .accountStatus(1)
                .version(0)
                .createTime(now)
                .updateTime(now)
                .build();
        accountRepository.save(account);
        log.info("积分账户开户成功, accountNo={}, userId={}", account.getAccountNo(), userId);
        return account;
    }

    public PointsAccount closeAccount(String userId) {
        PointsAccount account = getActiveAccount(userId);
        account.setAccountStatus(0);
        account.setUpdateTime(LocalDateTime.now());
        accountRepository.save(account);
        log.info("积分账户销户成功, accountNo={}, userId={}", account.getAccountNo(), userId);
        return account;
    }

    public PointsAccount freezeAccount(String userId) {
        PointsAccount account = getActiveAccount(userId);
        account.setAccountStatus(2);
        account.setUpdateTime(LocalDateTime.now());
        accountRepository.save(account);
        log.info("积分账户冻结成功, accountNo={}, userId={}", account.getAccountNo(), userId);
        return account;
    }

    public PointsAccount unfreezeAccount(String userId) {
        PointsAccount account = accountRepository.findByUserId(userId)
                .orElseThrow(() -> new PointsException(ErrorCode.ACCOUNT_NOT_FOUND, userId));
        if (!account.isFrozen()) {
            log.warn("账户非冻结状态，无需解冻, userId={}", userId);
            return account;
        }
        account.setAccountStatus(1);
        account.setUpdateTime(LocalDateTime.now());
        accountRepository.save(account);
        log.info("积分账户解冻成功, accountNo={}, userId={}", account.getAccountNo(), userId);
        return account;
    }

    public PointsAccount getActiveAccount(String userId) {
        PointsAccount account = accountRepository.findByUserId(userId)
                .orElseThrow(() -> new PointsException(ErrorCode.ACCOUNT_NOT_FOUND, userId));
        if (account.isFrozen()) {
            throw new PointsException(ErrorCode.ACCOUNT_FROZEN, userId);
        }
        if (account.isClosed()) {
            throw new PointsException(ErrorCode.ACCOUNT_CLOSED, userId);
        }
        return account;
    }
}
