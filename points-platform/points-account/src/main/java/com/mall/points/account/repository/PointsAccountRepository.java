package com.mall.points.account.repository;

import com.mall.points.account.entity.PointsAccount;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public class PointsAccountRepository {

    private final ConcurrentHashMap<Long, PointsAccount> store = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, PointsAccount> userIdIndex = new ConcurrentHashMap<>();

    public PointsAccount save(PointsAccount account) {
        store.put(account.getId(), account);
        userIdIndex.put(account.getUserId(), account);
        return account;
    }

    public Optional<PointsAccount> findById(Long id) {
        return Optional.ofNullable(store.get(id));
    }

    public Optional<PointsAccount> findByUserId(String userId) {
        return Optional.ofNullable(userIdIndex.get(userId));
    }

    public Optional<PointsAccount> findByAccountNo(String accountNo) {
        return store.values().stream()
                .filter(a -> accountNo.equals(a.getAccountNo()))
                .findFirst();
    }

    public boolean existsByUserId(String userId) {
        return userIdIndex.containsKey(userId);
    }

    public void delete(PointsAccount account) {
        store.remove(account.getId());
        userIdIndex.remove(account.getUserId());
    }

    public int updateWithVersion(PointsAccount account) {
        PointsAccount existing = store.get(account.getId());
        if (existing == null) {
            return 0;
        }
        if (!existing.getVersion().equals(account.getVersion())) {
            return 0;
        }
        account.setVersion(account.getVersion() + 1);
        store.put(account.getId(), account);
        userIdIndex.put(account.getUserId(), account);
        return 1;
    }

    public List<PointsAccount> findAll() {
        return new ArrayList<>(store.values());
    }
}
