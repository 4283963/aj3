package com.mall.points.common.util;

import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

@Slf4j
public class ResourceSingletonManager {

    private static volatile ResourceSingletonManager instance;

    private final ConcurrentHashMap<String, ResourceHolder<?>> resourceRegistry = new ConcurrentHashMap<>();

    private final ConcurrentHashMap<String, ReentrantLock> resourceLocks = new ConcurrentHashMap<>();

    private final Object initLock = new Object();

    private ResourceSingletonManager() {
    }

    public static ResourceSingletonManager getInstance() {
        if (instance == null) {
            synchronized (ResourceSingletonManager.class) {
                if (instance == null) {
                    instance = new ResourceSingletonManager();
                    log.info("ResourceSingletonManager 单例初始化完成");
                }
            }
        }
        return instance;
    }

    public <T> T acquire(String resourceKey, long timeoutMs, ResourceFactory<T> factory) {
        ReentrantLock lock = resourceLocks.computeIfAbsent(resourceKey, k -> new ReentrantLock());
        boolean locked;
        try {
            locked = lock.tryLock(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("资源锁获取被中断: " + resourceKey, e);
        }
        if (!locked) {
            log.error("获取资源锁超时: {}, 超时时间: {}ms", resourceKey, timeoutMs);
            throw new RuntimeException("资源繁忙，请稍后重试: " + resourceKey);
        }
        try {
            ResourceHolder<?> existing = resourceRegistry.get(resourceKey);
            if (existing != null && !existing.isExpired()) {
                existing.touch();
                log.debug("复用已存在的资源: {}, 持有者: {}, 线程: {}",
                        resourceKey, existing.getOwnerThread(), Thread.currentThread().getName());
                @SuppressWarnings("unchecked")
                T resource = (T) existing.getResource();
                return resource;
            }
            if (existing != null && existing.isExpired()) {
                log.warn("资源已过期，强制回收: {}, 持有者: {}, 超时时间: {}ms",
                        resourceKey, existing.getOwnerThread(), existing.getExpireAt() - System.currentTimeMillis());
                safeClose(existing.getResource());
                resourceRegistry.remove(resourceKey);
            }
            T resource = factory.create();
            ResourceHolder<T> holder = new ResourceHolder<>(resource, timeoutMs * 2);
            resourceRegistry.put(resourceKey, holder);
            log.info("创建新资源: {}, 工厂: {}, 线程: {}",
                    resourceKey, factory.getClass().getSimpleName(), Thread.currentThread().getName());
            return resource;
        } catch (Exception e) {
            lock.unlock();
            throw e;
        }
    }

    public void release(String resourceKey) {
        ReentrantLock lock = resourceLocks.get(resourceKey);
        if (lock == null || !lock.isHeldByCurrentThread()) {
            log.warn("释放资源失败: 当前线程未持有锁, resourceKey={}, thread={}",
                    resourceKey, Thread.currentThread().getName());
            return;
        }
        try {
            ResourceHolder<?> holder = resourceRegistry.remove(resourceKey);
            if (holder != null) {
                log.info("资源释放: {}, 持有者: {}", resourceKey, holder.getOwnerThread());
            }
        } finally {
            lock.unlock();
        }
    }

    public <T> T executeWithResource(String resourceKey, long timeoutMs,
                                     ResourceFactory<T> factory, ResourceCallback<T> callback) {
        T resource = acquire(resourceKey, timeoutMs, factory);
        try {
            return callback.execute(resource);
        } finally {
            release(resourceKey);
        }
    }

    public void forceRelease(String resourceKey) {
        ReentrantLock lock = resourceLocks.get(resourceKey);
        if (lock != null && lock.isLocked()) {
            while (lock.isHeldByCurrentThread() || lock.tryLock()) {
                try {
                    ResourceHolder<?> holder = resourceRegistry.remove(resourceKey);
                    if (holder != null) {
                        safeClose(holder.getResource());
                        log.warn("强制释放资源: {}", resourceKey);
                    }
                    break;
                } finally {
                    if (lock.isHeldByCurrentThread()) {
                        lock.unlock();
                    }
                }
            }
        } else {
            resourceRegistry.remove(resourceKey);
        }
    }

    public boolean isResourceInUse(String resourceKey) {
        ReentrantLock lock = resourceLocks.get(resourceKey);
        return lock != null && lock.isLocked();
    }

    public ResourceStatus getResourceStatus(String resourceKey) {
        ResourceHolder<?> holder = resourceRegistry.get(resourceKey);
        ReentrantLock lock = resourceLocks.get(resourceKey);
        return ResourceStatus.builder()
                .resourceKey(resourceKey)
                .inUse(lock != null && lock.isLocked())
                .lockHolder(lock != null && lock.isLocked() ? lock.toString() : null)
                .registered(holder != null)
                .expired(holder != null && holder.isExpired())
                .ownerThread(holder != null ? holder.getOwnerThread() : null)
                .build();
    }

    private void safeClose(Object resource) {
        if (resource instanceof AutoCloseable) {
            try {
                ((AutoCloseable) resource).close();
            } catch (Exception e) {
                log.error("资源关闭异常: {}", e.getMessage());
            }
        }
    }

    @FunctionalInterface
    public interface ResourceFactory<T> {
        T create();
    }

    @FunctionalInterface
    public interface ResourceCallback<T> {
        void execute(T resource) throws Exception;
    }

    private static class ResourceHolder<T> {
        private final T resource;
        private final long expireAt;
        private final String ownerThread;
        private long lastAccessTime;

        ResourceHolder(T resource, long ttlMs) {
            this.resource = resource;
            this.expireAt = System.currentTimeMillis() + ttlMs;
            this.ownerThread = Thread.currentThread().getName();
            this.lastAccessTime = System.currentTimeMillis();
        }

        T getResource() {
            return resource;
        }

        boolean isExpired() {
            return System.currentTimeMillis() > expireAt;
        }

        String getOwnerThread() {
            return ownerThread;
        }

        long getExpireAt() {
            return expireAt;
        }

        void touch() {
            this.lastAccessTime = System.currentTimeMillis();
        }
    }

    @lombok.Data
    @lombok.Builder
    public static class ResourceStatus {
        private String resourceKey;
        private boolean inUse;
        private String lockHolder;
        private boolean registered;
        private boolean expired;
        private String ownerThread;
    }
}
