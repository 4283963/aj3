package com.mall.points.deduction.strategy;

import com.mall.points.common.enums.ErrorCode;
import com.mall.points.common.exception.PointsException;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class DirectDeductionStrategy implements DeductionStrategy {

    @Override
    public String getName() {
        return "DIRECT";
    }

    @Override
    public long calculateDeduction(long availablePoints, long requestedPoints, Object context) {
        if (availablePoints < requestedPoints) {
            throw new PointsException(ErrorCode.INSUFFICIENT_POINTS,
                    "可用积分: " + availablePoints + ", 请求扣减: " + requestedPoints);
        }
        return requestedPoints;
    }

    @Override
    public boolean supportsBatch() {
        return true;
    }
}
