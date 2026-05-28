package com.mall.points;

import com.mall.points.account.entity.PointsAccount;
import com.mall.points.account.entity.PointsLedger;
import com.mall.points.account.repository.PointsAccountRepository;
import com.mall.points.account.repository.PointsLedgerRepository;
import com.mall.points.account.service.AccountService;
import com.mall.points.account.service.PointsAccumulateService;
import com.mall.points.account.service.PointsBalanceService;
import com.mall.points.common.enums.MerchantType;
import com.mall.points.common.enums.PointsType;
import com.mall.points.common.enums.TransactionStatus;
import com.mall.points.common.monitor.*;
import com.mall.points.common.util.PaginatedStatisticsEngine;
import com.mall.points.common.util.ResourceSingletonManager;
import com.mall.points.common.util.SnowflakeIdGenerator;
import com.mall.points.common.util.SqlIndexAdvisor;
import com.mall.points.deduction.engine.CompensationService;
import com.mall.points.deduction.engine.DeductionEngine;
import com.mall.points.deduction.engine.DeductionResult;
import com.mall.points.deduction.lock.DistributedLockManager;
import com.mall.points.deduction.strategy.BatchDeductionStrategy;
import com.mall.points.deduction.strategy.DirectDeductionStrategy;
import com.mall.points.rules.entity.CrossMerchantRule;
import com.mall.points.rules.entity.SettlementRule;
import com.mall.points.rules.engine.RuleEngine;
import com.mall.points.rules.engine.RuleRepository;
import com.mall.points.rules.service.SettlementService;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

@Slf4j
public class PointsPlatformApplication {

    public static void main(String[] args) {
        log.info("=== 购物中心积分中台系统启动 ===");

        PointsAccountRepository accountRepo = new PointsAccountRepository();
        PointsLedgerRepository ledgerRepo = new PointsLedgerRepository();
        AccountService accountService = new AccountService(accountRepo);
        PointsAccumulateService accumulateService = new PointsAccumulateService(
                accountRepo, ledgerRepo, accountService);
        PointsBalanceService balanceService = new PointsBalanceService(
                accountRepo, ledgerRepo, accountService);

        RuleRepository ruleRepo = new RuleRepository();
        RuleEngine ruleEngine = new RuleEngine(ruleRepo);
        SettlementService settlementService = new SettlementService(ruleEngine);

        DistributedLockManager lockManager = new DistributedLockManager();
        DeductionEngine deductionEngine = new DeductionEngine(
                accountRepo, ledgerRepo, lockManager);
        deductionEngine.registerStrategy(new DirectDeductionStrategy());
        deductionEngine.registerStrategy(new BatchDeductionStrategy());
        CompensationService compensationService = new CompensationService(ledgerRepo);

        initializeRules(ruleRepo);
        SnowflakeIdGenerator idGen = SnowflakeIdGenerator.getInstance();

        demoOpenAccounts(accountService);
        demoAccumulatePoints(accumulateService, settlementService, idGen);
        demoQueryBalance(balanceService);
        demoCrossMerchantRedeem(deductionEngine, settlementService, idGen);
        demoConcurrentDeduction(deductionEngine, settlementService, idGen);
        demoRollback(deductionEngine, balanceService, idGen);
        demoCompensation(compensationService);
        demoBatchDeduction(deductionEngine, settlementService, idGen);
        demoResourceSingletonManager();
        demoPaginatedStatistics(ledgerRepo);
        demoSqlIndexAdvisor();
        demoEnvironmentMonitor();

        log.info("=== 购物中心积分中台系统所有演示完成 ===");
    }

    private static void initializeRules(RuleRepository ruleRepo) {
        SnowflakeIdGenerator idGen = SnowflakeIdGenerator.getInstance();
        LocalDateTime now = LocalDateTime.now();

        SettlementRule supermarketRule = SettlementRule.builder()
                .id(idGen.nextId())
                .ruleCode("RULE_SM_001")
                .ruleName("超市积分规则")
                .merchantType("SUPERMARKET")
                .earnRate(1.0)
                .redeemRate(1.0)
                .dailyEarnLimit(50000L)
                .singleEarnLimit(5000L)
                .priority(1)
                .effectiveFrom(now.minusDays(1))
                .effectiveTo(now.plusYears(1))
                .status(1)
                .createTime(now)
                .updateTime(now)
                .build();
        ruleRepo.saveSettlementRule(supermarketRule);

        SettlementRule restaurantRule = SettlementRule.builder()
                .id(idGen.nextId())
                .ruleCode("RULE_RS_001")
                .ruleName("餐饮积分规则")
                .merchantType("RESTAURANT")
                .earnRate(1.0)
                .redeemRate(1.0)
                .dailyEarnLimit(100000L)
                .singleEarnLimit(10000L)
                .priority(1)
                .effectiveFrom(now.minusDays(1))
                .effectiveTo(now.plusYears(1))
                .status(1)
                .createTime(now)
                .updateTime(now)
                .build();
        ruleRepo.saveSettlementRule(restaurantRule);

        SettlementRule cinemaRule = SettlementRule.builder()
                .id(idGen.nextId())
                .ruleCode("RULE_CN_001")
                .ruleName("影院积分规则")
                .merchantType("CINEMA")
                .earnRate(2.0)
                .redeemRate(1.0)
                .dailyEarnLimit(200000L)
                .singleEarnLimit(20000L)
                .priority(2)
                .effectiveFrom(now.minusDays(1))
                .effectiveTo(now.plusYears(1))
                .status(1)
                .createTime(now)
                .updateTime(now)
                .build();
        ruleRepo.saveSettlementRule(cinemaRule);

        CrossMerchantRule supermarketToCinema = CrossMerchantRule.builder()
                .id(idGen.nextId())
                .ruleCode("CROSS_SM_TO_CN")
                .sourceMerchantType("SUPERMARKET")
                .targetMerchantType("CINEMA")
                .conversionRate(0.8)
                .minRedeemPoints(100L)
                .maxRedeemPoints(10000L)
                .status(1)
                .effectiveFrom(now.minusDays(1))
                .effectiveTo(now.plusYears(1))
                .createTime(now)
                .updateTime(now)
                .build();
        ruleRepo.saveCrossMerchantRule(supermarketToCinema);

        CrossMerchantRule restaurantToCinema = CrossMerchantRule.builder()
                .id(idGen.nextId())
                .ruleCode("CROSS_RS_TO_CN")
                .sourceMerchantType("RESTAURANT")
                .targetMerchantType("CINEMA")
                .conversionRate(0.9)
                .minRedeemPoints(100L)
                .maxRedeemPoints(20000L)
                .status(1)
                .effectiveFrom(now.minusDays(1))
                .effectiveTo(now.plusYears(1))
                .createTime(now)
                .updateTime(now)
                .build();
        ruleRepo.saveCrossMerchantRule(restaurantToCinema);

        CrossMerchantRule allToSupermarket = CrossMerchantRule.builder()
                .id(idGen.nextId())
                .ruleCode("CROSS_ALL_TO_SM")
                .sourceMerchantType("ALL")
                .targetMerchantType("SUPERMARKET")
                .conversionRate(1.0)
                .minRedeemPoints(10L)
                .maxRedeemPoints(50000L)
                .status(1)
                .effectiveFrom(now.minusDays(1))
                .effectiveTo(now.plusYears(1))
                .createTime(now)
                .updateTime(now)
                .build();
        ruleRepo.saveCrossMerchantRule(allToSupermarket);

        log.info("清算规则初始化完成: 商户规则3条, 跨店规则3条");
    }

    private static void demoOpenAccounts(AccountService accountService) {
        log.info("--- 场景1: 用户开户 ---");
        accountService.openAccount("U1001");
        accountService.openAccount("U1002");
        accountService.openAccount("U1003");
        log.info("开户完成: U1001, U1002, U1003");
    }

    private static void demoAccumulatePoints(PointsAccumulateService accumulateService,
                                               SettlementService settlementService,
                                               SnowflakeIdGenerator idGen) {
        log.info("--- 场景2: 跨店积分累计 ---");

        accumulateService.accumulate("U1001", "M001", "SUPERMARKET",
                new BigDecimal("128.50"), PointsType.CONSUMPTION, "ORDER_SM_001",
                1.0, idGen.nextIdString());
        log.info("超市消费128.50元 → 累计积分: {}",
                settlementService.calculateEarnPoints("M001", "SUPERMARKET", new BigDecimal("128.50")));

        accumulateService.accumulate("U1001", "M002", "RESTAURANT",
                new BigDecimal("358.00"), PointsType.CONSUMPTION, "ORDER_RS_001",
                1.0, idGen.nextIdString());
        log.info("餐饮消费358元 → 累计积分: {}",
                settlementService.calculateEarnPoints("M002", "RESTAURANT", new BigDecimal("358.00")));

        accumulateService.accumulate("U1001", "M003", "CINEMA",
                new BigDecimal("200.00"), PointsType.ACTIVITY, "ORDER_CN_001",
                2.0, idGen.nextIdString());
        log.info("影院消费200元(2倍积分) → 累计积分: {}",
                settlementService.calculateEarnPoints("M003", "CINEMA", new BigDecimal("200.00")));

        accumulateService.giftPoints("U1001", 500L, "新用户注册赠送", idGen.nextIdString());

        accumulateService.accumulate("U1002", "M001", "SUPERMARKET",
                new BigDecimal("56.80"), PointsType.CONSUMPTION, "ORDER_SM_002",
                1.0, idGen.nextIdString());
        accumulateService.accumulate("U1002", "M002", "RESTAURANT",
                new BigDecimal("198.00"), PointsType.CONSUMPTION, "ORDER_RS_002",
                1.0, idGen.nextIdString());

        accumulateService.accumulate("U1003", "M003", "CINEMA",
                new BigDecimal("500.00"), PointsType.ACTIVITY, "ORDER_CN_002",
                2.0, idGen.nextIdString());
        accumulateService.giftPoints("U1003", 1000L, "会员升级赠送", idGen.nextIdString());

        log.info("积分累计完成");
    }

    private static void demoQueryBalance(PointsBalanceService balanceService) {
        log.info("--- 场景3: 积分余额查询 ---");
        for (String userId : new String[]{"U1001", "U1002", "U1003"}) {
            PointsAccount account = balanceService.getBalance(userId);
            log.info("用户{}积分余额: 总积分={}, 可用={}, 冻结={}",
                    userId, account.getTotalPoints(),
                    account.getAvailablePoints(), account.getFrozenPoints());
        }
    }

    private static void demoCrossMerchantRedeem(DeductionEngine deductionEngine,
                                                 SettlementService settlementService,
                                                 SnowflakeIdGenerator idGen) {
        log.info("--- 场景4: 跨店积分兑换 ---");

        long supermarketPoints = 200L;
        long convertedToCinema = settlementService.calculateCrossMerchantRedeem(
                "SUPERMARKET", "CINEMA", supermarketPoints);
        log.info("超市积分{} → 影院积分{} (兑换比率0.8)", supermarketPoints, convertedToCinema);

        String requestId = idGen.nextIdString();
        DeductionResult result1 = deductionEngine.deductWithCrossMerchant(
                "U1001", "SUPERMARKET", "M003", "CINEMA",
                supermarketPoints, "CROSS_REDEEM_001", requestId, convertedToCinema);
        log.info("跨店扣减结果: 成功={}, 幂等={}, 扣减积分={}",
                result1.isSuccess(), result1.isIdempotent(), result1.getDeductedPoints());

        DeductionResult idempotentResult = deductionEngine.deductWithCrossMerchant(
                "U1001", "SUPERMARKET", "M003", "CINEMA",
                supermarketPoints, "CROSS_REDEEM_001", requestId, convertedToCinema);
        log.info("幂等测试: 成功={}, 幂等命中={}",
                idempotentResult.isSuccess(), idempotentResult.isIdempotent());

        log.info("跨店兑换支持检测:");
        for (MerchantType source : MerchantType.values()) {
            for (MerchantType target : MerchantType.values()) {
                if (source != target) {
                    boolean supported = settlementService.canCrossMerchantRedeem(
                            source.name(), target.name());
                    if (supported) {
                        log.info("  {} → {}: 支持", source.getDescription(), target.getDescription());
                    }
                }
            }
        }
    }

    private static void demoConcurrentDeduction(DeductionEngine deductionEngine,
                                                 SettlementService settlementService,
                                                 SnowflakeIdGenerator idGen) {
        log.info("--- 场景5: 高并发扣减 ---");
        int threadCount = 10;
        int deductionsPerThread = 5;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch latch = new CountDownLatch(threadCount);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failCount = new AtomicInteger(0);
        AtomicInteger idempotentCount = new AtomicInteger(0);

        String[][] orders = {
                {"U1001", "M001", "SUPERMARKET", "DEDuct_SM_"},
                {"U1002", "M002", "RESTAURANT", "DEDuct_RS_"},
                {"U1003", "M003", "CINEMA", "DEDuct_CN_"},
        };

        long startTime = System.currentTimeMillis();
        for (int t = 0; t < threadCount; t++) {
            final int threadId = t;
            executor.submit(() -> {
                try {
                    for (int i = 0; i < deductionsPerThread; i++) {
                        try {
                            String[] order = orders[threadId % 3];
                            long points = 10L + (threadId * 3L + i);
                            String requestId = order[3] + threadId + "_" + i;
                            DeductionResult result = deductionEngine.deduct(
                                    order[0], order[1], order[2], points,
                                    PointsType.CONSUMPTION, order[3] + threadId + "_" + i,
                                    requestId, "DIRECT");
                            if (result.isSuccess()) {
                                if (result.isIdempotent()) {
                                    idempotentCount.incrementAndGet();
                                } else {
                                    successCount.incrementAndGet();
                                }
                            } else {
                                failCount.incrementAndGet();
                            }
                        } catch (Exception e) {
                            failCount.incrementAndGet();
                        }
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        executor.shutdown();

        long costTime = System.currentTimeMillis() - startTime;
        log.info("高并发扣减完成: 总请求={}, 成功={}, 失败={}, 幂等={}, 耗时={}ms, TPS={}",
                threadCount * deductionsPerThread,
                successCount.get(), failCount.get(), idempotentCount.get(),
                costTime, (threadCount * deductionsPerThread * 1000L / Math.max(costTime, 1)));
    }

    private static void demoRollback(DeductionEngine deductionEngine,
                                      PointsBalanceService balanceService,
                                      SnowflakeIdGenerator idGen) {
        log.info("--- 场景6: 冲正补偿 ---");
        String requestId = idGen.nextIdString();
        DeductionResult original = deductionEngine.deduct(
                "U1002", "M001", "SUPERMARKET", 50L,
                PointsType.CONSUMPTION, "ROLLBACK_TEST_001",
                requestId, "DIRECT");
        log.info("原始扣减: 成功={}, 扣减={}", original.isSuccess(), original.getDeductedPoints());

        long balanceBefore = balanceService.getAvailablePoints("U1002");
        log.info("冲正前余额: {}", balanceBefore);

        DeductionResult rollback = deductionEngine.rollback(requestId, "订单取消");
        log.info("冲正结果: 成功={}, 冲正积分={}, 幂等={}",
                rollback.isSuccess(), rollback.getDeductedPoints(), rollback.isIdempotent());

        long balanceAfter = balanceService.getAvailablePoints("U1002");
        log.info("冲正后余额: {}, 冲正验证: {}", balanceAfter,
                balanceAfter == balanceBefore + original.getDeductedPoints() ? "通过" : "异常");
    }

    private static void demoCompensation(CompensationService compensationService) {
        log.info("--- 场景7: 对账报告 ---");
        CompensationService.CompensationReport report = compensationService.generateReport(
                LocalDateTime.now().minusDays(1), LocalDateTime.now().plusDays(1));
        log.info("对账报告: 总交易={}, 成功={}, 失败={}, 处理中={}, 冲正={}, 总积分={}",
                report.getTotalTransactions(), report.getSuccessCount(),
                report.getFailCount(), report.getProcessingCount(),
                report.getRollbackCount(), report.getTotalPoints());
    }

    private static void demoBatchDeduction(DeductionEngine deductionEngine,
                                            SettlementService settlementService,
                                            SnowflakeIdGenerator idGen) {
        log.info("--- 场景8: 批量扣减策略 ---");
        String requestId = idGen.nextIdString();
        DeductionResult batchResult = deductionEngine.deduct(
                "U1003", "M003", "CINEMA", 300L,
                PointsType.ACTIVITY, "BATCH_REDEEM_001",
                requestId, "BATCH");
        log.info("批量扣减: 成功={}, 扣减积分={}",
                batchResult.isSuccess(), batchResult.getDeductedPoints());
    }

    private static void demoResourceSingletonManager() {
        log.info("=== 场景9: 单例资源管理器 - 解决串口 PortInUseException 类问题 ===");

        ResourceSingletonManager resourceManager = ResourceSingletonManager.getInstance();
        String serialPortKey = "SERIAL_PORT_COM1";

        log.info("模拟问题: 多线程同时打开串口会触发 gnu.io.PortInUseException");
        log.info("解决方案: ResourceSingletonManager 统一管理资源 + 可重入锁 + 超时自动释放");

        ExecutorService executor = Executors.newFixedThreadPool(5);
        CountDownLatch latch = new CountDownLatch(5);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failCount = new AtomicInteger(0);

        for (int i = 0; i < 5; i++) {
            final int threadId = i;
            executor.submit(() -> {
                try {
                    resourceManager.executeWithResource(
                            serialPortKey,
                            2000,
                            () -> {
                                log.debug("[线程{}] 模拟打开串口 /dev/ttyS{}", threadId, threadId % 4);
                                return "SerialPort-" + threadId;
                            },
                            resource -> {
                                log.info("[线程{}] 获取串口资源成功: {}, 休眠500ms模拟业务",
                                        threadId, resource);
                                try {
                                    Thread.sleep(500);
                                } catch (InterruptedException e) {
                                    Thread.currentThread().interrupt();
                                }
                            }
                    );
                    successCount.incrementAndGet();
                } catch (Exception e) {
                    log.warn("[线程{}] 获取串口资源失败: {}", threadId, e.getMessage());
                    failCount.incrementAndGet();
                } finally {
                    latch.countDown();
                }
            });
        }

        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        executor.shutdown();

        log.info("串口资源访问测试: 成功={}, 失败={} (失败是因为锁竞争，而不是 PortInUseException)",
                successCount.get(), failCount.get());

        ResourceSingletonManager.ResourceStatus status = resourceManager.getResourceStatus(serialPortKey);
        log.info("资源状态: key={}, inUse={}, registered={}, owner={}",
                status.getResourceKey(), status.isInUse(),
                status.isRegistered(), status.getOwnerThread());

        resourceManager.forceRelease(serialPortKey);
        log.info("强制释放资源后状态: inUse={}",
                resourceManager.getResourceStatus(serialPortKey).isInUse());
    }

    private static void demoPaginatedStatistics(PointsLedgerRepository ledgerRepo) {
        log.info("=== 场景10: 分页统计引擎 - 解决 MySQLTimeoutException 类问题 ===");

        PaginatedStatisticsEngine statsEngine = new PaginatedStatisticsEngine(100, 3, 5000);

        log.info("模拟问题: 统计上千个仓位的月度能耗报表，SQL缺索引导致全表扫描超时");
        log.info("解决方案: 游标分页查询 + 内存聚合 + 并行统计 + 超时保护");

        SnowflakeIdGenerator idGen = SnowflakeIdGenerator.getInstance();
        List<Map<String, Object>> energyData = new ArrayList<>();
        String[] merchantTypes = {"SUPERMARKET", "RESTAURANT", "CINEMA", "PARKING", "DEPARTMENT_STORE"};
        Random random = new Random(42);

        for (int i = 0; i < 2000; i++) {
            Map<String, Object> record = new HashMap<>();
            record.put("id", (long) i);
            record.put("merchantId", "M" + String.format("%04d", i % 500));
            record.put("merchantType", merchantTypes[i % 5]);
            record.put("energyKwh", 100 + random.nextInt(900));
            record.put("month", "2026-0" + ((i % 6) + 1));
            record.put("cost", new BigDecimal(100 + random.nextInt(900) * 0.8).setScale(2, BigDecimal.ROUND_DOWN));
            energyData.add(record);
        }

        log.info("模拟数据量: {} 条能耗记录", energyData.size());

        PaginatedStatisticsEngine.StatisticsResult<Map<String, Double>> result = statsEngine.executeCursorPagination(
                "月度能耗统计",
                () -> (long) energyData.size(),
                page -> {
                    try {
                        Thread.sleep(50);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    int start = page.getPage() * page.getPageSize();
                    int end = Math.min(start + page.getPageSize(), energyData.size());
                    if (start >= energyData.size()) {
                        return Collections.emptyList();
                    }
                    return energyData.subList(start, end);
                },
                item -> String.valueOf(item.get("id")),
                () -> new HashMap<String, Double>() {{
                    put("totalEnergy", 0.0);
                    put("totalCost", 0.0);
                    put("recordCount", 0.0);
                    put("supermarketEnergy", 0.0);
                    put("restaurantEnergy", 0.0);
                    put("cinemaEnergy", 0.0);
                }},
                (acc, item) -> {
                    double energy = ((Number) item.get("energyKwh")).doubleValue();
                    double cost = ((BigDecimal) item.get("cost")).doubleValue();
                    acc.merge("totalEnergy", energy, Double::sum);
                    acc.merge("totalCost", cost, Double::sum);
                    acc.merge("recordCount", 1.0, Double::sum);
                    String type = (String) item.get("merchantType");
                    if ("SUPERMARKET".equals(type)) {
                        acc.merge("supermarketEnergy", energy, Double::sum);
                    } else if ("RESTAURANT".equals(type)) {
                        acc.merge("restaurantEnergy", energy, Double::sum);
                    } else if ("CINEMA".equals(type)) {
                        acc.merge("cinemaEnergy", energy, Double::sum);
                    }
                }
        );

        if (result.isSuccess()) {
            log.info("统计结果: 总记录={}, 处理={}, 页数={}, 耗时={}ms",
                    result.getTotalRecords(), result.getProcessedRecords(),
                    result.getPageCount(), result.getCostMs());
            Map<String, Double> data = result.getResult();
            log.info("能耗汇总: 总电量={:.2f}KWh, 总费用={:.2f}元, 记录数={}",
                    data.get("totalEnergy"), data.get("totalCost"),
                    data.get("recordCount").intValue());
            log.info("分商户类型: 超市={:.2f}KWh, 餐饮={:.2f}KWh, 影院={:.2f}KWh",
                    data.get("supermarketEnergy"), data.get("restaurantEnergy"),
                    data.get("cinemaEnergy"));
        } else {
            log.error("统计失败: {}", result.getErrorMessage());
        }

        log.info("--- 并行分页统计演示 ---");
        PaginatedStatisticsEngine.StatisticsResult<Map<String, Double>> parallelResult =
                statsEngine.executeParallelPagination(
                        "并行能耗统计",
                        () -> (long) energyData.size(),
                        page -> {
                            try {
                                Thread.sleep(30);
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                            int start = page.getPage() * page.getPageSize();
                            int end = Math.min(start + page.getPageSize(), energyData.size());
                            if (start >= energyData.size()) {
                                return Collections.emptyList();
                            }
                            return new ArrayList<>(energyData.subList(start, end));
                        },
                        item -> String.valueOf(item.get("id")),
                        () -> new HashMap<String, Double>() {{
                            put("totalEnergy", 0.0);
                            put("totalCost", 0.0);
                        }},
                        (acc, item) -> {
                            double energy = ((Number) item.get("energyKwh")).doubleValue();
                            double cost = ((BigDecimal) item.get("cost")).doubleValue();
                            acc.merge("totalEnergy", energy, Double::sum);
                            acc.merge("totalCost", cost, Double::sum);
                        }
                );

        if (parallelResult.isSuccess()) {
            log.info("并行统计结果: 总记录={}, 处理={}, 页数={}, 耗时={}ms",
                    parallelResult.getTotalRecords(), parallelResult.getProcessedRecords(),
                    parallelResult.getPageCount(), parallelResult.getCostMs());
            log.info("性能对比: 串行{}ms vs 并行{}ms, 加速比={:.2f}x",
                    result.getCostMs(), parallelResult.getCostMs(),
                    (double) result.getCostMs() / parallelResult.getCostMs());
        }
    }

    private static void demoSqlIndexAdvisor() {
        log.info("=== 场景11: SQL索引优化建议 - 解决索引缺失导致超时问题 ===");

        SqlIndexAdvisor advisor = new SqlIndexAdvisor();

        log.info("--- 问题SQL分析: 统计月度能耗报表 ---");
        String problemSql = "SELECT merchant_id, merchant_type, SUM(energy_kwh) as total_energy " +
                "FROM energy_consumption " +
                "WHERE report_month = '2026-05' AND status = 1 " +
                "GROUP BY merchant_id, merchant_type " +
                "ORDER BY total_energy DESC " +
                "LIMIT 1000";

        log.info("待分析SQL: {}", problemSql);

        List<SqlIndexAdvisor.IndexSuggestion> suggestions = advisor.analyze(problemSql, 5000, 50000);

        if (suggestions.isEmpty()) {
            log.info("未发现索引问题");
        } else {
            log.info("发现 {} 个索引优化建议:", suggestions.size());
            for (SqlIndexAdvisor.IndexSuggestion suggestion : suggestions) {
                log.info("  表: {}, 索引: {}, 类型: {}, 预期收益: {}%",
                        suggestion.getTableName(), suggestion.getIndexName(),
                        suggestion.getIndexType(), suggestion.getExpectedBenefit());
                log.info("  原因: {}", suggestion.getReason());
                log.info("  SQL: {}", advisor.generateCreateIndexSql(suggestion));
            }
        }

        log.info("--- 典型场景SQL分析 ---");
        String[] typicalSqls = {
                "SELECT * FROM points_ledger WHERE user_id = 'U1001' AND merchant_type = 'CINEMA' ORDER BY create_time DESC LIMIT 20",
                "SELECT merchant_id, SUM(points) FROM points_ledger WHERE create_time BETWEEN '2026-05-01' AND '2026-05-31' GROUP BY merchant_id",
                "SELECT p.* FROM points_ledger p JOIN points_account a ON p.account_id = a.id WHERE a.user_id = 'U1001' AND p.points > 100",
                "SELECT * FROM settlement_rule WHERE merchant_type = 'CINEMA' AND status = 1 AND priority > 0 ORDER BY priority DESC"
        };

        for (int i = 0; i < typicalSqls.length; i++) {
            log.info("  SQL{}: {}", i + 1, typicalSqls[i].length() > 80 ?
                    typicalSqls[i].substring(0, 80) + "..." : typicalSqls[i]);
            List<SqlIndexAdvisor.IndexSuggestion> s = advisor.analyze(typicalSqls[i], 100 + i * 200, 10000 + i * 5000);
            for (SqlIndexAdvisor.IndexSuggestion suggestion : s) {
                log.info("    建议: {} ON {} ({}) - 收益{}%",
                        suggestion.getIndexName(), suggestion.getTableName(),
                        String.join(", ", suggestion.getColumns()),
                        suggestion.getExpectedBenefit());
            }
            if (s.isEmpty()) {
                log.info("    无需优化");
            }
        }

        log.info("--- 索引缺失风险评估 ---");
        String highRiskSql = "SELECT * FROM t_order WHERE YEAR(create_time) = 2026 AND status IN (1,2,3) " +
                "ORDER BY amount DESC LIMIT 100";
        List<SqlIndexAdvisor.IndexSuggestion> highRisk = advisor.analyze(highRiskSql, 8000, 100000);
        log.info("高风险SQL分析: 预期扫描10万行，执行8秒");
        for (SqlIndexAdvisor.IndexSuggestion suggestion : highRisk) {
            log.info("  紧急建议: 创建索引 {} ON {} ({})",
                    suggestion.getIndexName(), suggestion.getTableName(),
                    String.join(", ", suggestion.getColumns()));
            log.info("  创建语句: {}", advisor.generateCreateIndexSql(suggestion));
        }
    }

    private static void demoEnvironmentMonitor() {
        log.info("=== 场景12: 特种仓储环境监控 - 湿度超标自动告警与设备控制 ===");

        SlidingWindowEngine slidingWindowEngine = new SlidingWindowEngine(120, 12, 0.95);

        AlertNotificationService.SmsGateway smsGateway = (phone, message) -> {
            log.info("[模拟短信] 发送至{}: {}", phone, message.length() > 60 ? message.substring(0, 60) + "..." : message);
            return true;
        };

        AlertNotificationService.ApiGateway apiGateway = (url, payload) -> {
            log.info("[模拟API] 调用{}: payload={}", url, payload);
            return true;
        };

        AlertNotificationService alertService = new AlertNotificationService(
                30, 20, smsGateway, apiGateway);

        DeviceControlService.DeviceController deviceController = new DeviceControlService.DeviceController() {
            @Override
            public boolean setPower(String deviceId, int power) {
                log.info("[模拟设备] {} 功率调节至 {}%", deviceId, power);
                return true;
            }

            @Override
            public boolean turnOn(String deviceId) {
                log.info("[模拟设备] {} 开机", deviceId);
                return true;
            }

            @Override
            public boolean turnOff(String deviceId) {
                log.info("[模拟设备] {} 关机", deviceId);
                return true;
            }

            @Override
            public int getCurrentPower(String deviceId) {
                return 50;
            }
        };

        DeviceControlService deviceService = new DeviceControlService(60, deviceController);

        deviceService.registerDevice("DEHUM_001", "A区除湿机", "WH-A001",
                DeviceControlService.DeviceType.DEHUMIDIFIER, 30);
        deviceService.registerDevice("DEHUM_002", "A区备用除湿机", "WH-A001",
                DeviceControlService.DeviceType.DEHUMIDIFIER, 20);

        EnvironmentMonitorCoordinator coordinator = new EnvironmentMonitorCoordinator(
                slidingWindowEngine, alertService, deviceService);

        EnvironmentMonitorCoordinator.MonitorRule rule = EnvironmentMonitorCoordinator.MonitorRule.builder()
                .warehouseCode("WH-A001")
                .warehouseName("名贵字画专属仓A001")
                .humidityThreshold(60.0)
                .consecutiveMinutes(120)
                .notifyPhone("13800138000")
                .notifyApiUrl("http://warehouse-center/api/alert/humidity")
                .autoControlDevice(true)
                .initialDevicePower(30)
                .minDevicePower(10)
                .maxDevicePower(100)
                .build();
        coordinator.registerRule(rule);

        log.info("--- 阶段1: 模拟湿度传感器连续上报数据 ---");
        log.info("规则: 湿度阈值=60%, 连续120分钟超标触发告警, 自动调节除湿机功率");

        String[] timeSlots = {
                "10:00", "10:10", "10:20", "10:30", "10:40", "10:50",
                "11:00", "11:10", "11:20", "11:30", "11:40", "11:50",
                "12:00", "12:10", "12:20", "12:30", "12:40", "12:50",
                "13:00", "13:10"
        };

        double[] humidityValues = {
                55.0, 57.0, 59.0, 61.5, 62.0, 62.5,
                63.0, 63.5, 64.0, 64.5, 65.0, 65.5,
                66.0, 66.5, 67.0, 67.5, 68.0, 68.5,
                69.0, 69.5
        };

        boolean alertTriggered = false;
        for (int i = 0; i < timeSlots.length; i++) {
            SensorReading reading = SensorReading.builder()
                    .id((long) i)
                    .sensorId("SENSOR_HUM_001")
                    .warehouseCode("WH-A001")
                    .location("A区-名贵字画区")
                    .humidity(humidityValues[i])
                    .threshold(60.0)
                    .type(SensorReading.ReadingType.HUMIDITY)
                    .readingTime(LocalDateTime.now().minusMinutes(200 - i * 10L))
                    .build();

            EnvironmentMonitorCoordinator.MonitorResult result = coordinator.processSensorReading(reading);

            if (result.isAlertFired() && !alertTriggered) {
                alertTriggered = true;
                log.info("");
                log.info("★★★ 告警触发！时间点: {}，当前湿度: {}%，阈值: {}%",
                        timeSlots[i], humidityValues[i], 60.0);
                log.info("★★★ 已发送短信至: 13800138000");
                log.info("★★★ 已调用仓储中心API: http://warehouse-center/api/alert/humidity");
                log.info("★★★ 已自动调节除湿机功率");
                log.info("");

                if (result.getControlResult() != null) {
                    for (DeviceControlService.ControlResult.DeviceControlResult dcr :
                            result.getControlResult().getDeviceResults()) {
                        log.info("  设备: {}, 功率: {}% → {}%, 成功: {}",
                                dcr.getDeviceName(), dcr.getPreviousPower(),
                                dcr.getCurrentPower(), dcr.isSuccess());
                    }
                }
            } else if (result.isProcessed() && !result.isAlertFired()) {
                log.debug("采样点 {}: 湿度={}%, 窗口内超标={}/{}",
                        timeSlots[i], humidityValues[i],
                        result.getWindowResult() != null ? result.getWindowResult().getAboveThresholdCount() : 0,
                        result.getWindowResult() != null ? result.getWindowResult().getTotalReadings() : 0);
            }
        }

        if (!alertTriggered) {
            log.info("由于演示数据量限制，告警未触发。实际场景中连续120分钟湿度>60%将触发告警。");
        }

        log.info("--- 阶段2: 模拟环境恢复正常 ---");
        log.info("模拟湿度传感器恢复到正常范围...");

        for (int i = 0; i < 5; i++) {
            SensorReading reading = SensorReading.builder()
                    .id(100L + i)
                    .sensorId("SENSOR_HUM_001")
                    .warehouseCode("WH-A001")
                    .location("A区-名贵字画区")
                    .humidity(50.0 + i * 2)
                    .threshold(60.0)
                    .type(SensorReading.ReadingType.HUMIDITY)
                    .readingTime(LocalDateTime.now().plusMinutes(i * 10L))
                    .build();

            EnvironmentMonitorCoordinator.MonitorResult result = coordinator.processSensorReading(reading);
            if (result.isRecovered()) {
                log.info("✓ 环境已恢复正常，告警状态自动重置");
                break;
            }
        }

        log.info("--- 阶段3: 设备状态查询 ---");
        List<DeviceControlService.DeviceStatus> devices = deviceService.getDevicesByWarehouse("WH-A001");
        for (DeviceControlService.DeviceStatus device : devices) {
            log.info("设备: {} [{}], 类型: {}, 状态: {}, 当前功率: {}%",
                    device.getDeviceName(), device.getDeviceId(),
                    device.getType(), device.getStatus(),
                    device.getCurrentPower());
        }

        log.info("--- 阶段4: 模拟手动强制重置告警 ---");
        coordinator.forceResetAlert("WH-A001");
        EnvironmentMonitorCoordinator.MonitorResult status = coordinator.getCurrentStatus("WH-A001");
        log.info("告警状态已重置: alertFired={}", status.isAlertFired());

        log.info("--- 监控规则说明 ---");
        log.info("1. 特种仓位(名贵字画)湿度阈值: 60%");
        log.info("2. 连续120分钟(2小时)超标触发告警");
        log.info("3. 告警动作: 短信通知 + API调用仓储中心 + 除湿机自动加大功率");
        log.info("4. 设备控制: 根据湿度超出比例自动计算目标功率(10%-100%)");
        log.info("5. 冷却机制: 同一告警30分钟内不重复通知，每日最多20次");
    }
}
