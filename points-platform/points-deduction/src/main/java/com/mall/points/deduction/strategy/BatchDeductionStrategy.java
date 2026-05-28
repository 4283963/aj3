package com.mall.points.deduction.strategy;

import com.mall.points.common.enums.ErrorCode;
import com.mall.points.common.exception.PointsException;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;

@Slf4j
public class BatchDeductionStrategy implements DeductionStrategy {

    @Override
    public String getName() {
        return "BATCH";
    }

    @Override
    public long calculateDeduction(long availablePoints, long requestedPoints, Object context) {
        if (availablePoints < requestedPoints) {
            long partial = availablePoints;
            log.info("部分扣减: 可用={}, 请求={}, 实际扣减={}",
                    availablePoints, requestedPoints, partial);
            return partial;
        }
        return requestedPoints;
    }

    public List<Long> splitBatchDeduction(long totalPoints, long perBatch, int batchSize) {
        if (perBatch <= 0) {
            throw new PointsException(ErrorCode.POINTS_NEGATIVE, "每批积分必须大于0");
        }
        List<Long> batches = new ArrayList<>();
        long remaining = totalPoints;
        while (remaining > 0) {
            long currentBatch = Math.min(remaining, perBatch);
            batches.add(currentBatch);
            remaining -= currentBatch;
            if (batchSize > 0 && batches.size() >= batchSize) {
                break;
            }
        }
        log.info("批量扣减拆分: 总积分={}, 每批={}, 批次数={}",
                totalPoints, perBatch, batches.size());
        return batches;
    }

    @Override
    public boolean supportsBatch() {
        return true;
    }
}
