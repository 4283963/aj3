package com.mall.points.common.util;

import com.mall.points.common.enums.ErrorCode;
import com.mall.points.common.exception.PointsException;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class AmountUtils {

    private AmountUtils() {
    }

    public static long yuanToPoints(BigDecimal amount, double rate) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new PointsException(ErrorCode.POINTS_NEGATIVE, "消费金额必须大于0");
        }
        BigDecimal points = amount.multiply(BigDecimal.valueOf(rate))
                .setScale(0, RoundingMode.DOWN);
        return points.longValue();
    }

    public static BigDecimal pointsToYuan(long points, double rate) {
        if (points <= 0) {
            throw new PointsException(ErrorCode.POINTS_NEGATIVE, "积分数量必须大于0");
        }
        if (rate <= 0) {
            throw new PointsException(ErrorCode.RULE_CONDITION_NOT_MATCH, "兑换比率无效");
        }
        return BigDecimal.valueOf(points)
                .divide(BigDecimal.valueOf(rate), 2, RoundingMode.DOWN);
    }

    public static long calculateEarnPoints(BigDecimal amount, double earnRate) {
        return yuanToPoints(amount, earnRate);
    }

    public static BigDecimal calculateRedeemAmount(long points, double redeemRate) {
        return pointsToYuan(points, redeemRate);
    }

    public static boolean isValidPoints(long points) {
        return points > 0;
    }

    public static void checkPointsRange(long points) {
        if (points <= 0) {
            throw new PointsException(ErrorCode.POINTS_NEGATIVE);
        }
        if (points > 1000000) {
            throw new PointsException(ErrorCode.POINTS_EXCEED_LIMIT);
        }
    }
}
