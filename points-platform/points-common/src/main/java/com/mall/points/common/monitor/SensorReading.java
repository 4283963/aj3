package com.mall.points.common.monitor;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class SensorReading {

    private Long id;

    private String sensorId;

    private String warehouseCode;

    private String location;

    private double temperature;

    private double humidity;

    private double threshold;

    private ReadingType type;

    private LocalDateTime readingTime;

    private boolean isAboveThreshold;

    public enum ReadingType {
        HUMIDITY,
        TEMPERATURE,
        SMOKE,
        GAS
    }

    public boolean checkAboveThreshold() {
        switch (type) {
            case HUMIDITY:
                return humidity > threshold;
            case TEMPERATURE:
                return temperature > threshold;
            case SMOKE:
                return humidity > threshold;
            case GAS:
                return humidity > threshold;
            default:
                return false;
        }
    }
}
