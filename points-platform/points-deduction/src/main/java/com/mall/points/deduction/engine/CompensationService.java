package com.mall.points.deduction.engine;

import com.mall.points.account.entity.PointsLedger;
import com.mall.points.account.repository.PointsLedgerRepository;
import com.mall.points.common.enums.TransactionStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@RequiredArgsConstructor
public class CompensationService {

    private final PointsLedgerRepository ledgerRepository;

    public List<PointsLedger> findProcessingTransactions(LocalDateTime beforeTime) {
        return ledgerRepository.findAll()
                .stream()
                .filter(l -> l.getStatus() == TransactionStatus.PROCESSING)
                .filter(l -> l.getCreateTime().isBefore(beforeTime))
                .collect(Collectors.toList());
    }

    public void markAsFailed(String requestId, String reason) {
        PointsLedger ledger = ledgerRepository.findByRequestId(requestId).orElse(null);
        if (ledger != null && ledger.getStatus() != TransactionStatus.SUCCESS) {
            ledger.setStatus(TransactionStatus.FAIL);
            ledger.setRemark("补偿失败: " + reason);
            ledger.setUpdateTime(LocalDateTime.now());
            ledgerRepository.save(ledger);
            log.info("补偿标记失败, requestId={}, reason={}", requestId, reason);
        }
    }

    public void markAsCancelled(String requestId, String reason) {
        PointsLedger ledger = ledgerRepository.findByRequestId(requestId).orElse(null);
        if (ledger != null && ledger.getStatus() != TransactionStatus.SUCCESS) {
            ledger.setStatus(TransactionStatus.CANCELLED);
            ledger.setRemark("补偿取消: " + reason);
            ledger.setUpdateTime(LocalDateTime.now());
            ledgerRepository.save(ledger);
            log.info("补偿标记取消, requestId={}, reason={}", requestId, reason);
        }
    }

    public CompensationReport generateReport(LocalDateTime startTime, LocalDateTime endTime) {
        List<PointsLedger> allTransactions = ledgerRepository.findAll()
                .stream()
                .filter(l -> !l.getCreateTime().isBefore(startTime) && !l.getCreateTime().isAfter(endTime))
                .collect(Collectors.toList());
        long successCount = allTransactions.stream()
                .filter(l -> l.getStatus() == TransactionStatus.SUCCESS)
                .count();
        long failCount = allTransactions.stream()
                .filter(l -> l.getStatus() == TransactionStatus.FAIL)
                .count();
        long processingCount = allTransactions.stream()
                .filter(l -> l.getStatus() == TransactionStatus.PROCESSING)
                .count();
        long rollbackCount = allTransactions.stream()
                .filter(l -> l.getStatus() == TransactionStatus.ROLLBACK)
                .count();
        long totalPoints = allTransactions.stream()
                .filter(l -> l.getStatus() == TransactionStatus.SUCCESS)
                .mapToLong(PointsLedger::getPoints)
                .sum();
        return CompensationReport.builder()
                .startTime(startTime)
                .endTime(endTime)
                .totalTransactions(allTransactions.size())
                .successCount(successCount)
                .failCount(failCount)
                .processingCount(processingCount)
                .rollbackCount(rollbackCount)
                .totalPoints(totalPoints)
                .build();
    }

    @lombok.Data
    @lombok.Builder
    public static class CompensationReport {
        private LocalDateTime startTime;
        private LocalDateTime endTime;
        private long totalTransactions;
        private long successCount;
        private long failCount;
        private long processingCount;
        private long rollbackCount;
        private long totalPoints;
    }
}
