package com.mall.points.deduction.lock;

import com.mall.points.common.Constants;
import com.mall.points.common.enums.ErrorCode;
import com.mall.points.common.exception.PointsException;
import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

@Slf4j
public class DistributedLockManager {

    private final ConcurrentHashMap<String, LockEntry> lockStore = new ConcurrentHashMap<>();
    private final ReentrantLock storeLock = new ReentrantLock();

    public boolean tryLock(String key, long timeoutMs) {
        String lockKey = Constants.LOCK_KEY_PREFIX + key;
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            storeLock.lock();
            try {
                LockEntry existing = lockStore.get(lockKey);
                if (existing == null || existing.isExpired()) {
                    LockEntry entry = new LockEntry(lockKey,
                            System.currentTimeMillis() + Constants.LOCK_EXPIRE_SECONDS * 1000L,
                            Thread.currentThread().getId());
                    lockStore.put(lockKey, entry);
                    log.debug("获取分布式锁成功, key={}", key);
                    return true;
                }
            } finally {
                storeLock.unlock();
            }
            try {
                TimeUnit.MILLISECONDS.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        log.warn("获取分布式锁超时, key={}, timeout={}ms", key, timeoutMs);
        return false;
    }

    public void unlock(String key) {
        String lockKey = Constants.LOCK_KEY_PREFIX + key;
        storeLock.lock();
        try {
            LockEntry entry = lockStore.get(lockKey);
            if (entry != null && entry.getOwnerThreadId() == Thread.currentThread().getId()) {
                lockStore.remove(lockKey);
                log.debug("释放分布式锁成功, key={}", key);
            }
        } finally {
            storeLock.unlock();
        }
    }

    public <T> T executeWithLock(String key, long timeoutMs, LockCallback<T> callback) {
        boolean locked = tryLock(key, timeoutMs);
        if (!locked) {
            throw new PointsException(ErrorCode.LOCK_ACQUIRE_FAIL, key);
        }
        try {
            return callback.execute();
        } finally {
            unlock(key);
        }
    }

    @FunctionalInterface
    public interface LockCallback<T> {
        T execute();
    }

    private static class LockEntry {
        private final String key;
        private final long expireTime;
        private final long ownerThreadId;

        LockEntry(String key, long expireTime, long ownerThreadId) {
            this.key = key;
            this.expireTime = expireTime;
            this.ownerThreadId = ownerThreadId;
        }

        boolean isExpired() {
            return System.currentTimeMillis() > expireTime;
        }

        long getOwnerThreadId() {
            return ownerThreadId;
        }
    }
}
