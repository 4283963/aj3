package com.mall.points.account.entity;

import com.mall.points.common.enums.PointsType;
import com.mall.points.common.enums.TransactionStatus;
import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Builder
public class PointsLedger {

    private Long id;

    private String ledgerNo;

    private Long accountId;

    private String userId;

    private String merchantId;

    private String merchantType;

    private PointsType pointsType;

    private Long points;

    private Long balanceAfter;

    private TransactionStatus status;

    private String orderNo;

    private BigDecimal orderAmount;

    private String remark;

    private String requestId;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
