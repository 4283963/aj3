package com.mall.points.common.monitor;

import lombok.Builder;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicInteger;

@Slf4j
public class SlidingWindowEngine {

    private final ConcurrentHashMap<String, WarehouseMonitorContext> contextMap = new ConcurrentHashMap<>();

    private final int windowMinutes;

    private final int minReadingsForAlert;

    private final double consecutiveRatio;

    public SlidingWindowEngine() {
        this(120, 12, 0.95);
    }

    public SlidingWindowEngine(int windowMinutes, int minReadingsForAlert, double consecutiveRatio) {
        this.windowMinutes = windowMinutes;
        this.minReadingsForAlert = minReadingsForAlert;
        this.consecutiveRatio = consecutiveRatio;
        log.info("滑动窗口引擎初始化: 窗口={}分钟, 最小采样数={}, 连续超标率={}",
                windowMinutes, minReadingsForAlert, consecutiveRatio);
    }

    public WindowAnalysisResult analyze(String warehouseCode, SensorReading reading) {
        WarehouseMonitorContext context = contextMap.computeIfAbsent(
                warehouseCode, k -> new WarehouseMonitorContext(k, windowMinutes));

        context.addReading(reading);
        List<SensorReading> windowData = context.getWindowReadings();

        if (windowData.size() < minReadingsForAlert) {
            return WindowAnalysisResult.builder()
                    .warehouseCode(warehouseCode)
                    .totalReadings(windowData.size())
                    .aboveThresholdCount(countAboveThreshold(windowData))
                    .alertTriggered(false)
                    .reason("采样数据不足: " + windowData.size() + "/" + minReadingsForAlert)
                    .windowStart(context.getWindowStart())
                    .windowEnd(context.getWindowEnd())
                    .build();
        }

        int aboveCount = countAboveThreshold(windowData);
        double ratio = (double) aboveCount / windowData.size();
        boolean allAbove = checkAllConsecutiveAbove(windowData);

        boolean alertTriggered = allAbove || ratio >= consecutiveRatio;

        WindowAnalysisResult result = WindowAnalysisResult.builder()
                .warehouseCode(warehouseCode)
                .totalReadings(windowData.size())
                .aboveThresholdCount(aboveCount)
                .ratio(ratio)
                .alertTriggered(alertTriggered)
                .allConsecutiveAbove(allAbove)
                .windowStart(context.getWindowStart())
                .windowEnd(context.getWindowEnd())
                .windowReadings(new ArrayList<>(windowData))
                .build();

        if (alertTriggered) {
            result.setReason(String.format("湿度连续超标: %d/%d条, 比率=%.2f%%, 全连续=%s",
                    aboveCount, windowData.size(), ratio * 100, allAbove));
        } else {
            result.setReason(String.format("未达阈值: %d/%d条, 比率=%.2f%%",
                    aboveCount, windowData.size(), ratio * 100));
        }

        if (alertTriggered && !context.isAlertFired()) {
            context.markAlertFired();
            result.setFirstAlert(true);
            log.warn("[{}] 触发告警: {}", warehouseCode, result.getReason());
        } else if (alertTriggered && context.isAlertFired()) {
            result.setFirstAlert(false);
            result.setAlertTriggered(false);
            result.setReason("告警已触发，等待冷却期结束");
        }

        if (!alertTriggered && context.isAlertFired()) {
            context.resetAlert();
            log.info("[{}] 环境已恢复正常，告警状态重置", warehouseCode);
        }

        return result;
    }

    private int countAboveThreshold(List<SensorReading> readings) {
        int count = 0;
        for (SensorReading reading : readings) {
            if (reading.isAboveThreshold()) {
                count++;
            }
        }
        return count;
    }

    private boolean checkAllConsecutiveAbove(List<SensorReading> readings) {
        if (readings.isEmpty()) {
            return false;
        }
        for (SensorReading reading : readings) {
            if (!reading.isAboveThreshold()) {
                return false;
            }
        }
        return true;
    }

    public WarehouseMonitorContext getContext(String warehouseCode) {
        return contextMap.get(warehouseCode);
    }

    public void forceResetAlert(String warehouseCode) {
        WarehouseMonitorContext context = contextMap.get(warehouseCode);
        if (context != null) {
            context.resetAlert();
            log.info("[{}] 告警状态已强制重置", warehouseCode);
        }
    }

    public List<String> getActiveWarehouses() {
        return new ArrayList<>(contextMap.keySet());
    }

    @Data
    @Builder
    public static class WindowAnalysisResult {
        private String warehouseCode;
        private int totalReadings;
        private int aboveThresholdCount;
        private double ratio;
        private boolean alertTriggered;
        private boolean allConsecutiveAbove;
        private boolean firstAlert;
        private String reason;
        private LocalDateTime windowStart;
        private LocalDateTime windowEnd;
        private List<SensorReading> windowReadings;
    }

    static class WarehouseMonitorContext {
        private final String warehouseCode;
        private final int windowMinutes;
        private final ConcurrentLinkedDeque<SensorReading> readings = new ConcurrentLinkedDeque<>();
        private volatile boolean alertFired = false;
        private volatile LocalDateTime alertFiredTime;
        private final AtomicInteger readingCount = new AtomicInteger(0);

        WarehouseMonitorContext(String warehouseCode, int windowMinutes) {
            this.warehouseCode = warehouseCode;
            this.windowMinutes = windowMinutes;
        }

        void addReading(SensorReading reading) {
            readings.offer(reading);
            readingCount.incrementAndGet();
            evictExpiredReadings();
        }

        private void evictExpiredReadings() {
            LocalDateTime cutoff = LocalDateTime.now().minusMinutes(windowMinutes);
            while (!readings.isEmpty() && readings.peek().getReadingTime().isBefore(cutoff)) {
                readings.poll();
            }
        }

        List<SensorReading> getWindowReadings() {
            evictExpiredReadings();
            return new ArrayList<>(readings);
        }

        LocalDateTime getWindowStart() {
            return LocalDateTime.now().minusMinutes(windowMinutes);
        }

        LocalDateTime getWindowEnd() {
            return LocalDateTime.now();
        }

        boolean isAlertFired() {
            return alertFired;
        }

        void markAlertFired() {
            this.alertFired = true;
            this.alertFiredTime = LocalDateTime.now();
        }

        void resetAlert() {
            this.alertFired = false;
            this.alertFiredTime = null;
        }

        LocalDateTime getAlertFiredTime() {
            return alertFiredTime;
        }

        int getTotalReadingCount() {
            return readingCount.get();
        }
    }
}
