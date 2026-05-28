package com.mall.points.common.monitor;

import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.util.*;

@Slf4j
@RequiredArgsConstructor
public class EnvironmentMonitorCoordinator {

    private final SlidingWindowEngine slidingWindowEngine;
    private final AlertNotificationService alertNotificationService;
    private final DeviceControlService deviceControlService;

    private final Map<String, MonitorRule> ruleRegistry = new HashMap<>();

    public void registerRule(MonitorRule rule) {
        ruleRegistry.put(rule.getWarehouseCode(), rule);
        log.info("监控规则注册: 仓位={}, 湿度阈值={}%, 超标时长={}分钟",
                rule.getWarehouseCode(), rule.getHumidityThreshold(), rule.getConsecutiveMinutes());
    }

    public MonitorResult processSensorReading(SensorReading reading) {
        String warehouseCode = reading.getWarehouseCode();
        MonitorRule rule = ruleRegistry.get(warehouseCode);

        if (rule == null) {
            log.debug("仓位{}无监控规则，跳过处理", warehouseCode);
            return MonitorResult.builder()
                    .warehouseCode(warehouseCode)
                    .processed(false)
                    .reason("无监控规则")
                    .build();
        }

        reading.setThreshold(rule.getHumidityThreshold());
        reading.setAboveThreshold(reading.checkAboveThreshold());

        SlidingWindowEngine.WindowAnalysisResult windowResult =
                slidingWindowEngine.analyze(warehouseCode, reading);

        MonitorResult result = MonitorResult.builder()
                .warehouseCode(warehouseCode)
                .processed(true)
                .windowResult(windowResult)
                .reading(reading)
                .rule(rule)
                .build();

        if (windowResult.isAlertTriggered() && windowResult.isFirstAlert()) {
            log.warn("=== [{}] 湿度连续超标告警触发 ===", warehouseCode);
            log.warn("湿度={}%, 阈值={}%, 窗口采样={}条, 超标={}条",
                    reading.getHumidity(), rule.getHumidityThreshold(),
                    windowResult.getTotalReadings(), windowResult.getAboveThresholdCount());

            String alertMessage = String.format(
                    "【仓储告警】仓位%s湿度连续%d分钟超标！当前湿度%.1f%%，阈值%.1f%%，请立即处理。",
                    warehouseCode, rule.getConsecutiveMinutes(),
                    reading.getHumidity(), rule.getHumidityThreshold());

            if (rule.getNotifyPhone() != null || rule.getNotifyApiUrl() != null) {
                AlertNotificationService.NotificationResult notifyResult =
                        alertNotificationService.sendAlert(
                                warehouseCode,
                                "HUMIDITY_EXCEEDED",
                                alertMessage,
                                rule.getNotifyPhone(),
                                rule.getNotifyApiUrl());
                result.setNotificationResult(notifyResult);
                log.info("告警通知结果: 成功={}, 跳过={}, 渠道数={}",
                        notifyResult.isSuccess(),
                        notifyResult.isSkipped(),
                        notifyResult.getChannelResults() != null ? notifyResult.getChannelResults().size() : 0);
            }

            if (rule.isAutoControlDevice()) {
                int targetPower = deviceControlService.calculateTargetPower(
                        reading.getHumidity(),
                        rule.getHumidityThreshold(),
                        rule.getInitialDevicePower(),
                        rule.getMinDevicePower(),
                        rule.getMaxDevicePower());

                String controlReason = String.format("湿度超标自动调节: %.1f%% > %.1f%%",
                        reading.getHumidity(), rule.getHumidityThreshold());

                DeviceControlService.ControlResult controlResult =
                        deviceControlService.adjustDehumidifierPower(
                                warehouseCode, targetPower, controlReason);
                result.setControlResult(controlResult);

                log.info("设备自动控制结果: 成功={}, 目标功率={}%, 设备数={}",
                        controlResult.isSuccess(),
                        targetPower,
                        controlResult.getDeviceResults() != null ? controlResult.getDeviceResults().size() : 0);
            }

            result.setAlertFired(true);
        } else if (!windowResult.isAlertTriggered() && windowResult.getReason().contains("已恢复")) {
            log.info("[{}] 环境已恢复正常", warehouseCode);
            result.setRecovered(true);
        }

        return result;
    }

    public MonitorResult getCurrentStatus(String warehouseCode) {
        MonitorRule rule = ruleRegistry.get(warehouseCode);
        SlidingWindowEngine.WarehouseMonitorContext context = slidingWindowEngine.getContext(warehouseCode);

        return MonitorResult.builder()
                .warehouseCode(warehouseCode)
                .rule(rule)
                .alertFired(context != null && context.isAlertFired())
                .alertFiredTime(context != null ? context.getAlertFiredTime() : null)
                .build();
    }

    public List<MonitorResult> getAllStatus() {
        List<MonitorResult> results = new ArrayList<>();
        for (String warehouseCode : ruleRegistry.keySet()) {
            results.add(getCurrentStatus(warehouseCode));
        }
        return results;
    }

    public void forceResetAlert(String warehouseCode) {
        slidingWindowEngine.forceResetAlert(warehouseCode);
        alertNotificationService.resetNotificationLimit(warehouseCode + ":HUMIDITY_EXCEEDED");
        log.info("[{}] 告警已强制重置", warehouseCode);
    }

    @Data
    @Builder
    public static class MonitorResult {
        private String warehouseCode;
        private boolean processed;
        private boolean alertFired;
        private boolean recovered;
        private String reason;
        private SensorReading reading;
        private MonitorRule rule;
        private SlidingWindowEngine.WindowAnalysisResult windowResult;
        private AlertNotificationService.NotificationResult notificationResult;
        private DeviceControlService.ControlResult controlResult;
        private LocalDateTime alertFiredTime;
    }

    @Data
    @Builder
    public static class MonitorRule {
        private String warehouseCode;
        private String warehouseName;
        private double humidityThreshold;
        private int consecutiveMinutes;
        private String notifyPhone;
        private String notifyApiUrl;
        private boolean autoControlDevice;
        private int initialDevicePower;
        private int minDevicePower;
        private int maxDevicePower;
    }
}
