package com.mall.points.common.util;

import lombok.Builder;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

@Slf4j
public class PaginatedStatisticsEngine {

    private final int defaultPageSize;
    private final int maxParallelism;
    private final long queryTimeoutMs;

    public PaginatedStatisticsEngine() {
        this(500, 4, 30000);
    }

    public PaginatedStatisticsEngine(int defaultPageSize, int maxParallelism, long queryTimeoutMs) {
        this.defaultPageSize = defaultPageSize;
        this.maxParallelism = maxParallelism;
        this.queryTimeoutMs = queryTimeoutMs;
    }

    public <T, R> StatisticsResult<R> executeCursorPagination(
            String taskName,
            Supplier<Long> totalCountSupplier,
            Function<QueryPage, List<T>> pageFetcher,
            Function<T, String> keyExtractor,
            Supplier<R> accumulatorFactory,
            BiConsumer<R, T> accumulator) {

        long startTime = System.currentTimeMillis();
        long totalCount = totalCountSupplier.get();
        log.info("[{}] 开始分页统计, 总记录数={}, 页大小={}, 超时={}ms",
                taskName, totalCount, defaultPageSize, queryTimeoutMs);

        if (totalCount == 0) {
            return StatisticsResult.<R>builder()
                    .taskName(taskName)
                    .totalRecords(0)
                    .processedRecords(0)
                    .pageCount(0)
                    .success(true)
                    .result(accumulatorFactory.get())
                    .costMs(System.currentTimeMillis() - startTime)
                    .build();
        }

        R result = accumulatorFactory.get();
        AtomicLong processedRecords = new AtomicLong(0);
        AtomicInteger pageCount = new AtomicInteger(0);
        AtomicInteger errorCount = new AtomicInteger(0);
        Set<String> processedKeys = ConcurrentHashMap.newKeySet();

        int totalPages = (int) Math.ceil((double) totalCount / defaultPageSize);
        String cursor = null;

        for (int page = 0; page < totalPages; page++) {
            long pageStartTime = System.currentTimeMillis();
            QueryPage queryPage = QueryPage.builder()
                    .page(page)
                    .pageSize(defaultPageSize)
                    .cursor(cursor)
                    .timeoutMs(queryTimeoutMs)
                    .build();

            List<T> pageData;
            try {
                pageData = fetchPageWithTimeout(pageFetcher, queryPage, queryTimeoutMs);
            } catch (TimeoutException e) {
                log.error("[{}] 第{}页查询超时 (>{})ms, 已处理{}条记录",
                        taskName, page + 1, queryTimeoutMs, processedRecords.get());
                return StatisticsResult.<R>builder()
                        .taskName(taskName)
                        .totalRecords(totalCount)
                        .processedRecords(processedRecords.get())
                        .pageCount(pageCount.get())
                        .success(false)
                        .errorMessage("第" + (page + 1) + "页查询超时")
                        .result(result)
                        .costMs(System.currentTimeMillis() - startTime)
                        .build();
            } catch (Exception e) {
                log.error("[{}] 第{}页查询异常: {}", taskName, page + 1, e.getMessage());
                errorCount.incrementAndGet();
                if (errorCount.get() >= 3) {
                    return StatisticsResult.<R>builder()
                            .taskName(taskName)
                            .totalRecords(totalCount)
                            .processedRecords(processedRecords.get())
                            .pageCount(pageCount.get())
                            .success(false)
                            .errorMessage("连续失败，已中止: " + e.getMessage())
                            .result(result)
                            .costMs(System.currentTimeMillis() - startTime)
                            .build();
                }
                continue;
            }

            if (pageData == null || pageData.isEmpty()) {
                log.info("[{}] 第{}页无数据，统计结束", taskName, page + 1);
                break;
            }

            for (T item : pageData) {
                String key = keyExtractor.apply(item);
                if (key != null && processedKeys.add(key)) {
                    try {
                        accumulator.accept(result, item);
                        processedRecords.incrementAndGet();
                    } catch (Exception e) {
                        log.warn("[{}] 处理数据异常, key={}, error={}", taskName, key, e.getMessage());
                    }
                }
            }

            if (!pageData.isEmpty()) {
                T lastItem = pageData.get(pageData.size() - 1);
                cursor = keyExtractor.apply(lastItem);
            }

            pageCount.incrementAndGet();
            long pageCostMs = System.currentTimeMillis() - pageStartTime;
            log.debug("[{}] 第{}/{}页完成, 本页{}条, 累计{}条, 耗时{}ms",
                    taskName, page + 1, totalPages, pageData.size(),
                    processedRecords.get(), pageCostMs);

            if (pageCostMs > queryTimeoutMs * 0.8) {
                log.warn("[{}] 第{}页处理耗时接近阈值: {}ms, 建议优化查询或增加索引",
                        taskName, page + 1, pageCostMs);
            }
        }

        long totalCostMs = System.currentTimeMillis() - startTime;
        log.info("[{}] 分页统计完成, 总记录={}, 处理={}, 页数={}, 耗时={}ms, 平均每页={}ms",
                taskName, totalCount, processedRecords.get(), pageCount.get(),
                totalCostMs, totalCostMs / Math.max(pageCount.get(), 1));

        return StatisticsResult.<R>builder()
                .taskName(taskName)
                .totalRecords(totalCount)
                .processedRecords(processedRecords.get())
                .pageCount(pageCount.get())
                .success(true)
                .result(result)
                .costMs(totalCostMs)
                .build();
    }

    public <T, R> StatisticsResult<R> executeParallelPagination(
            String taskName,
            Supplier<Long> totalCountSupplier,
            Function<QueryPage, List<T>> pageFetcher,
            Function<T, String> keyExtractor,
            Supplier<R> accumulatorFactory,
            BiConsumer<R, T> accumulator) {

        long startTime = System.currentTimeMillis();
        long totalCount = totalCountSupplier.get();
        log.info("[{}] 开始并行分页统计, 总记录数={}, 页大小={}, 并行度={}",
                taskName, totalCount, defaultPageSize, maxParallelism);

        if (totalCount == 0) {
            return StatisticsResult.<R>builder()
                    .taskName(taskName)
                    .totalRecords(0)
                    .processedRecords(0)
                    .pageCount(0)
                    .success(true)
                    .result(accumulatorFactory.get())
                    .costMs(0)
                    .build();
        }

        int totalPages = (int) Math.ceil((double) totalCount / defaultPageSize);
        int parallelism = Math.min(maxParallelism, totalPages);
        ExecutorService executor = Executors.newFixedThreadPool(parallelism);

        try {
            R result = accumulatorFactory.get();
            AtomicLong processedRecords = new AtomicLong(0);
            AtomicInteger pageCount = new AtomicInteger(0);
            Set<String> processedKeys = ConcurrentHashMap.newKeySet();
            Object mergeLock = new Object();

            List<CompletableFuture<PartialResult<T>>> futures = new ArrayList<>();

            for (int page = 0; page < totalPages; page++) {
                final int currentPage = page;
                final QueryPage queryPage = QueryPage.builder()
                        .page(currentPage)
                        .pageSize(defaultPageSize)
                        .timeoutMs(queryTimeoutMs)
                        .build();

                CompletableFuture<PartialResult<T>> future = CompletableFuture.supplyAsync(() -> {
                    try {
                        List<T> data = fetchPageWithTimeout(pageFetcher, queryPage, queryTimeoutMs);
                        return PartialResult.<T>builder()
                                .page(currentPage)
                                .data(data != null ? data : Collections.emptyList())
                                .success(true)
                                .build();
                    } catch (Exception e) {
                        log.error("[{}] 第{}页查询失败: {}", taskName, currentPage + 1, e.getMessage());
                        return PartialResult.<T>builder()
                                .page(currentPage)
                                .data(Collections.emptyList())
                                .success(false)
                                .errorMessage(e.getMessage())
                                .build();
                    }
                }, executor);
                futures.add(future);
            }

            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

            for (CompletableFuture<PartialResult<T>> future : futures) {
                try {
                    PartialResult<T> partial = future.get();
                    if (partial.isSuccess()) {
                        synchronized (mergeLock) {
                            for (T item : partial.getData()) {
                                String key = keyExtractor.apply(item);
                                if (key != null && processedKeys.add(key)) {
                                    accumulator.accept(result, item);
                                    processedRecords.incrementAndGet();
                                }
                            }
                        }
                        pageCount.incrementAndGet();
                    }
                } catch (Exception e) {
                    log.error("[{}] 合并结果异常: {}", taskName, e.getMessage());
                }
            }

            long costMs = System.currentTimeMillis() - startTime;
            log.info("[{}] 并行分页统计完成, 总记录={}, 处理={}, 页数={}, 耗时={}ms",
                    taskName, totalCount, processedRecords.get(), pageCount.get(), costMs);

            return StatisticsResult.<R>builder()
                    .taskName(taskName)
                    .totalRecords(totalCount)
                    .processedRecords(processedRecords.get())
                    .pageCount(pageCount.get())
                    .success(true)
                    .result(result)
                    .costMs(costMs)
                    .build();

        } finally {
            executor.shutdown();
        }
    }

    private <T> List<T> fetchPageWithTimeout(
            Function<QueryPage, List<T>> pageFetcher,
            QueryPage queryPage,
            long timeoutMs) throws TimeoutException {

        ExecutorService executor = Executors.newSingleThreadExecutor();
        Future<List<T>> future = executor.submit(() -> pageFetcher.apply(queryPage));
        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new TimeoutException("查询超时: " + timeoutMs + "ms");
        } catch (ExecutionException e) {
            throw new RuntimeException("查询执行异常: " + e.getCause().getMessage(), e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("查询被中断", e);
        } finally {
            executor.shutdownNow();
        }
    }

    @Data
    @Builder
    public static class QueryPage {
        private int page;
        private int pageSize;
        private String cursor;
        private long timeoutMs;
    }

    @Data
    @Builder
    public static class PartialResult<T> {
        private int page;
        private List<T> data;
        private boolean success;
        private String errorMessage;
    }

    @Data
    @Builder
    public static class StatisticsResult<R> {
        private String taskName;
        private long totalRecords;
        private long processedRecords;
        private int pageCount;
        private boolean success;
        private String errorMessage;
        private R result;
        private long costMs;
    }
}
