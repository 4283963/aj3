package com.mall.points.deduction.engine;

import com.mall.points.account.entity.PointsLedger;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class DeductionResult {

    private boolean success;
    private boolean idempotent;
    private PointsLedger ledger;
    private long deductedPoints;
    private String message;

    public static DeductionResult success(PointsLedger ledger, boolean idempotent) {
        return DeductionResult.builder()
                .success(true)
                .idempotent(idempotent)
                .ledger(ledger)
                .deductedPoints(ledger != null ? ledger.getPoints() : 0L)
                .message(idempotent ? "幂等命中" : "扣减成功")
                .build();
    }

    public static DeductionResult failure(String message) {
        return DeductionResult.builder()
                .success(false)
                .idempotent(false)
                .message(message)
                .build();
    }
}
