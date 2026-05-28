package com.mall.points.common.monitor;

import lombok.Builder;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
public class DeviceControlService {

    private final ConcurrentHashMap<String, DeviceStatus> deviceRegistry = new ConcurrentHashMap<>();

    private final DeviceController deviceController;

    private final int minControlIntervalSeconds;

    public DeviceControlService(DeviceController deviceController) {
        this(60, deviceController);
    }

    public DeviceControlService(int minControlIntervalSeconds, DeviceController deviceController) {
        this.minControlIntervalSeconds = minControlIntervalSeconds;
        this.deviceController = deviceController;
        log.info("设备控制服务初始化: 最小控制间隔={}秒", minControlIntervalSeconds);
    }

    public void registerDevice(String deviceId, String deviceName, String warehouseCode,
                                DeviceType type, int initialPower) {
        DeviceStatus status = DeviceStatus.builder()
                .deviceId(deviceId)
                .deviceName(deviceName)
                .warehouseCode(warehouseCode)
                .type(type)
                .currentPower(initialPower)
                .targetPower(initialPower)
                .status(DeviceStatus.Status.ONLINE)
                .registeredTime(LocalDateTime.now())
                .lastControlTime(LocalDateTime.now().minusHours(1))
                .build();
        deviceRegistry.put(deviceId, status);
        log.info("设备注册: id={}, name={}, 仓位={}, 类型={}, 初始功率={}%",
                deviceId, deviceName, warehouseCode, type, initialPower);
    }

    public ControlResult adjustDehumidifierPower(String warehouseCode, int targetPower, String reason) {
        List<DeviceStatus> dehumidifiers = deviceRegistry.values().stream()
                .filter(d -> d.getWarehouseCode().equals(warehouseCode))
                .filter(d -> d.getType() == DeviceType.DEHUMIDIFIER)
                .filter(d -> d.getStatus() == DeviceStatus.Status.ONLINE)
                .toList();

        if (dehumidifiers.isEmpty()) {
            log.warn("仓位{}无可用除湿机", warehouseCode);
            return ControlResult.builder()
                    .success(false)
                    .warehouseCode(warehouseCode)
                    .reason("无可用除湿机")
                    .build();
        }

        List<ControlResult.DeviceControlResult> deviceResults = new ArrayList<>();

        for (DeviceStatus dehumidifier : dehumidifiers) {
            ControlResult.DeviceControlResult result = controlDevice(
                    dehumidifier.getDeviceId(), targetPower, reason);
            deviceResults.add(result);
        }

        boolean allSuccess = deviceResults.stream()
                .allMatch(ControlResult.DeviceControlResult::isSuccess);

        return ControlResult.builder()
                .success(allSuccess)
                .warehouseCode(warehouseCode)
                .targetPower(targetPower)
                .reason(reason)
                .deviceResults(deviceResults)
                .controlTime(LocalDateTime.now())
                .build();
    }

    public ControlResult.DeviceControlResult controlDevice(String deviceId, int targetPower, String reason) {
        DeviceStatus device = deviceRegistry.get(deviceId);
        if (device == null) {
            return ControlResult.DeviceControlResult.builder()
                    .deviceId(deviceId)
                    .success(false)
                    .reason("设备不存在")
                    .build();
        }

        if (device.getStatus() != DeviceStatus.Status.ONLINE) {
            return ControlResult.DeviceControlResult.builder()
                    .deviceId(deviceId)
                    .success(false)
                    .reason("设备状态异常: " + device.getStatus())
                    .build();
        }

        LocalDateTime now = LocalDateTime.now();
        long secondsSinceLastControl = java.time.Duration.between(
                device.getLastControlTime(), now).getSeconds();
        if (secondsSinceLastControl < minControlIntervalSeconds) {
            log.debug("设备{}控制间隔不足: {}s < {}s", deviceId, secondsSinceLastControl, minControlIntervalSeconds);
            return ControlResult.DeviceControlResult.builder()
                    .deviceId(deviceId)
                    .success(false)
                    .reason("控制间隔不足")
                    .skipped(true)
                    .build();
        }

        targetPower = Math.max(0, Math.min(100, targetPower));

        try {
            boolean success = deviceController.setPower(deviceId, targetPower);
            if (success) {
                device.setCurrentPower(targetPower);
                device.setTargetPower(targetPower);
                device.setLastControlTime(now);
                device.addControlHistory(reason, targetPower);
                log.info("设备{}功率调节成功: {}% → {}%, 原因={}",
                        deviceId, device.getCurrentPower(), targetPower, reason);
                return ControlResult.DeviceControlResult.builder()
                        .deviceId(deviceId)
                        .deviceName(device.getDeviceName())
                        .success(true)
                        .previousPower(device.getCurrentPower())
                        .currentPower(targetPower)
                        .build();
            } else {
                log.warn("设备{}功率调节失败", deviceId);
                return ControlResult.DeviceControlResult.builder()
                        .deviceId(deviceId)
                        .deviceName(device.getDeviceName())
                        .success(false)
                        .reason("设备控制器返回失败")
                        .build();
            }
        } catch (Exception e) {
            log.error("设备{}功率调节异常: {}", deviceId, e.getMessage());
            return ControlResult.DeviceControlResult.builder()
                    .deviceId(deviceId)
                    .deviceName(device.getDeviceName())
                    .success(false)
                    .reason(e.getMessage())
                    .build();
        }
    }

    public int calculateTargetPower(double currentHumidity, double threshold,
                                     int currentPower, int minPower, int maxPower) {
        double excessRatio = (currentHumidity - threshold) / threshold;
        if (excessRatio <= 0) {
            return Math.max(currentPower, minPower);
        }

        int powerIncrement = (int) Math.ceil(excessRatio * 50);
        int targetPower = Math.min(maxPower, currentPower + powerIncrement);

        log.debug("功率计算: 当前湿度={}%, 阈值={}%, 超出比例={}%, 当前功率={}%, 目标功率={}%",
                currentHumidity, threshold, excessRatio, currentPower, targetPower);

        return targetPower;
    }

    public DeviceStatus getDeviceStatus(String deviceId) {
        return deviceRegistry.get(deviceId);
    }

    public List<DeviceStatus> getDevicesByWarehouse(String warehouseCode) {
        return deviceRegistry.values().stream()
                .filter(d -> d.getWarehouseCode().equals(warehouseCode))
                .toList();
    }

    public List<DeviceStatus> getDevicesByType(DeviceType type) {
        return deviceRegistry.values().stream()
                .filter(d -> d.getType() == type)
                .toList();
    }

    public void updateDeviceStatus(String deviceId, DeviceStatus.Status status) {
        DeviceStatus device = deviceRegistry.get(deviceId);
        if (device != null) {
            device.setStatus(status);
            log.info("设备{}状态更新: {}", deviceId, status);
        }
    }

    @Data
    @Builder
    public static class ControlResult {
        private boolean success;
        private String warehouseCode;
        private int targetPower;
        private String reason;
        private List<DeviceControlResult> deviceResults;
        private LocalDateTime controlTime;

        @Data
        @Builder
        public static class DeviceControlResult {
            private String deviceId;
            private String deviceName;
            private boolean success;
            private boolean skipped;
            private String reason;
            private int previousPower;
            private int currentPower;
        }
    }

    public enum DeviceType {
        DEHUMIDIFIER,
        HUMIDIFIER,
        AIR_CONDITIONER,
        HEATER,
        VENTILATOR,
        ALARM
    }

    public interface DeviceController {
        boolean setPower(String deviceId, int power);
        boolean turnOn(String deviceId);
        boolean turnOff(String deviceId);
        int getCurrentPower(String deviceId);
    }

    @Data
    @Builder
    public static class DeviceStatus {
        private String deviceId;
        private String deviceName;
        private String warehouseCode;
        private DeviceType type;
        private int currentPower;
        private int targetPower;
        private Status status;
        private LocalDateTime registeredTime;
        private LocalDateTime lastControlTime;
        private final List<ControlHistory> controlHistory = new ArrayList<>();

        public enum Status {
            ONLINE,
            OFFLINE,
            FAULT,
            MAINTENANCE
        }

        void addControlHistory(String reason, int targetPower) {
            controlHistory.add(ControlHistory.builder()
                    .time(LocalDateTime.now())
                    .reason(reason)
                    .targetPower(targetPower)
                    .build());
        }

        @Data
        @Builder
        public static class ControlHistory {
            private LocalDateTime time;
            private String reason;
            private int targetPower;
        }
    }
}
