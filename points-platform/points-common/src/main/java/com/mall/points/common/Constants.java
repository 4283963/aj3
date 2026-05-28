package com.mall.points.common;

public final class Constants {

    private Constants() {
    }

    public static final int POINTS_PER_YUAN = 1;

    public static final int MAX_POINTS_PER_TRANSACTION = 100000;

    public static final int MIN_POINTS_PER_TRANSACTION = 1;

    public static final long POINTS_EXPIRE_DAYS = 365L;

    public static final String LOCK_KEY_PREFIX = "points:lock:";

    public static final int LOCK_EXPIRE_SECONDS = 30;

    public static final int IDEMPOTENT_EXPIRE_HOURS = 24;

    public static final int DEFAULT_RETRY_TIMES = 3;

    public static final long RETRY_INTERVAL_MS = 100L;

    public static final int BATCH_DEDUCTION_THRESHOLD = 1000;

    public static final int DEDUCTION_QUEUE_CAPACITY = 10000;
}
