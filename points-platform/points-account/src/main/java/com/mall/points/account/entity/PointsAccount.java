package com.mall.points.account.entity;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class PointsAccount {

    private Long id;

    private String accountNo;

    private String userId;

    private Long totalPoints;

    private Long availablePoints;

    private Long frozenPoints;

    private Integer accountStatus;

    private Integer version;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    public boolean isActive() {
        return accountStatus != null && accountStatus == 1;
    }

    public boolean isFrozen() {
        return accountStatus != null && accountStatus == 2;
    }

    public boolean isClosed() {
        return accountStatus != null && accountStatus == 0;
    }

    public boolean hasEnoughPoints(long required) {
        return availablePoints != null && availablePoints >= required;
    }
}
