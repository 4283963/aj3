package com.mall.points.common.monitor;

import lombok.Builder;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Slf4j
public class AlertNotificationService {

    private final ConcurrentHashMap<String, NotificationRecord> notificationHistory = new ConcurrentHashMap<>();

    private final int minIntervalMinutes;

    private final int maxDailyNotifications;

    private final SmsGateway smsGateway;

    private final ApiGateway apiGateway;

    public AlertNotificationService(SmsGateway smsGateway, ApiGateway apiGateway) {
        this(30, 20, smsGateway, apiGateway);
    }

    public AlertNotificationService(int minIntervalMinutes, int maxDailyNotifications,
                                     SmsGateway smsGateway, ApiGateway apiGateway) {
        this.minIntervalMinutes = minIntervalMinutes;
        this.maxDailyNotifications = maxDailyNotifications;
        this.smsGateway = smsGateway;
        this.apiGateway = apiGateway;
        log.info("告警通知服务初始化: 最小间隔={}分钟, 每日上限={}次", minIntervalMinutes, maxDailyNotifications);
    }

    public NotificationResult sendAlert(String warehouseCode, String alertType,
                                         String message, String phone, String apiUrl) {
        String alertKey = warehouseCode + ":" + alertType;

        if (!canSendNotification(alertKey)) {
            return NotificationResult.builder()
                    .success(false)
                    .alertKey(alertKey)
                    .reason("通知频率超限，已跳过")
                    .skipped(true)
                    .build();
        }

        List<NotificationResult.ChannelResult> channelResults = new ArrayList<>();

        if (phone != null && !phone.isEmpty()) {
            NotificationResult.ChannelResult smsResult = sendSms(phone, message);
            channelResults.add(smsResult);
        }

        if (apiUrl != null && !apiUrl.isEmpty()) {
            NotificationResult.ChannelResult apiResult = callApi(apiUrl, warehouseCode, alertType, message);
            channelResults.add(apiResult);
        }

        boolean allSuccess = channelResults.stream()
                .allMatch(NotificationResult.ChannelResult::isSuccess);
        boolean anySuccess = channelResults.stream()
                .anyMatch(NotificationResult.ChannelResult::isSuccess);

        recordNotification(alertKey, anySuccess);

        return NotificationResult.builder()
                .success(allSuccess)
                .alertKey(alertKey)
                .warehouseCode(warehouseCode)
                .message(message)
                .channelResults(channelResults)
                .sendTime(LocalDateTime.now())
                .build();
    }

    private NotificationResult.ChannelResult sendSms(String phone, String message) {
        try {
            boolean success = smsGateway.sendSms(phone, message);
            if (success) {
                log.info("短信发送成功: phone={}, message={}", phone,
                        message.length() > 50 ? message.substring(0, 50) + "..." : message);
            } else {
                log.warn("短信发送失败: phone={}", phone);
            }
            return NotificationResult.ChannelResult.builder()
                    .channel("SMS")
                    .target(phone)
                    .success(success)
                    .build();
        } catch (Exception e) {
            log.error("短信发送异常: phone={}, error={}", phone, e.getMessage());
            return NotificationResult.ChannelResult.builder()
                    .channel("SMS")
                    .target(phone)
                    .success(false)
                    .errorMessage(e.getMessage())
                    .build();
        }
    }

    private NotificationResult.ChannelResult callApi(String apiUrl, String warehouseCode,
                                                      String alertType, String message) {
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("warehouseCode", warehouseCode);
            payload.put("alertType", alertType);
            payload.put("message", message);
            payload.put("timestamp", LocalDateTime.now().toString());

            boolean success = apiGateway.callApi(apiUrl, payload);
            if (success) {
                log.info("API调用成功: url={}, warehouse={}", apiUrl, warehouseCode);
            } else {
                log.warn("API调用失败: url={}, warehouse={}", apiUrl, warehouseCode);
            }
            return NotificationResult.ChannelResult.builder()
                    .channel("API")
                    .target(apiUrl)
                    .success(success)
                    .build();
        } catch (Exception e) {
            log.error("API调用异常: url={}, error={}", apiUrl, e.getMessage());
            return NotificationResult.ChannelResult.builder()
                    .channel("API")
                    .target(apiUrl)
                    .success(false)
                    .errorMessage(e.getMessage())
                    .build();
        }
    }

    private boolean canSendNotification(String alertKey) {
        NotificationRecord record = notificationHistory.get(alertKey);
        if (record == null) {
            return true;
        }

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime cooldownUntil = record.getLastSendTime().plusMinutes(minIntervalMinutes);
        if (now.isBefore(cooldownUntil)) {
            log.debug("通知频率限制: key={}, 冷却至={}", alertKey, cooldownUntil);
            return false;
        }

        int todayCount = record.getTodayCount(now);
        if (todayCount >= maxDailyNotifications) {
            log.warn("今日通知已达上限: key={}, 今日次数={}/{}", alertKey, todayCount, maxDailyNotifications);
            return false;
        }

        return true;
    }

    private void recordNotification(String alertKey, boolean success) {
        NotificationRecord record = notificationHistory.computeIfAbsent(
                alertKey, k -> new NotificationRecord(k));
        record.recordSend(success);
    }

    public NotificationRecord getNotificationRecord(String alertKey) {
        return notificationHistory.get(alertKey);
    }

    public void resetNotificationLimit(String alertKey) {
        NotificationRecord record = notificationHistory.get(alertKey);
        if (record != null) {
            record.resetDailyCount();
            log.info("通知限制已重置: key={}", alertKey);
        }
    }

    @Data
    @Builder
    public static class NotificationResult {
        private boolean success;
        private boolean skipped;
        private String alertKey;
        private String warehouseCode;
        private String message;
        private String reason;
        private List<ChannelResult> channelResults;
        private LocalDateTime sendTime;

        @Data
        @Builder
        public static class ChannelResult {
            private String channel;
            private String target;
            private boolean success;
            private String errorMessage;
        }
    }

    public interface SmsGateway {
        boolean sendSms(String phone, String message);
    }

    public interface ApiGateway {
        boolean callApi(String url, Map<String, Object> payload);
    }

    static class NotificationRecord {
        private final String alertKey;
        private final List<LocalDateTime> sendTimes = new ArrayList<>();
        private final AtomicInteger successCount = new AtomicInteger(0);
        private final AtomicInteger failCount = new AtomicInteger(0);
        private volatile LocalDateTime lastSendTime;
        private volatile LocalDateTime lastSuccessTime;

        NotificationRecord(String alertKey) {
            this.alertKey = alertKey;
        }

        synchronized void recordSend(boolean success) {
            LocalDateTime now = LocalDateTime.now();
            sendTimes.add(now);
            lastSendTime = now;
            if (success) {
                successCount.incrementAndGet();
                lastSuccessTime = now;
            } else {
                failCount.incrementAndGet();
            }
        }

        int getTodayCount(LocalDateTime now) {
            LocalDateTime startOfDay = now.toLocalDate().atStartOfDay();
            return (int) sendTimes.stream()
                    .filter(t -> !t.isBefore(startOfDay))
                    .count();
        }

        void resetDailyCount() {
            LocalDateTime startOfDay = LocalDateTime.now().toLocalDate().atStartOfDay();
            sendTimes.removeIf(t -> t.isBefore(startOfDay));
        }

        String getAlertKey() {
            return alertKey;
        }

        LocalDateTime getLastSendTime() {
            return lastSendTime;
        }

        LocalDateTime getLastSuccessTime() {
            return lastSuccessTime;
        }

        int getTotalCount() {
            return sendTimes.size();
        }

        int getSuccessCount() {
            return successCount.get();
        }

        int getFailCount() {
            return failCount.get();
        }
    }
}
