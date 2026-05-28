package com.mall.points.deduction.strategy;

public interface DeductionStrategy {

    String getName();

    long calculateDeduction(long availablePoints, long requestedPoints, Object context);

    boolean supportsBatch();
}
