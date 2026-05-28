package com.mall.points.account.repository;

import com.mall.points.account.entity.PointsLedger;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public class PointsLedgerRepository {

    private final ConcurrentHashMap<Long, PointsLedger> store = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, PointsLedger> requestIdIndex = new ConcurrentHashMap<>();

    public PointsLedger save(PointsLedger ledger) {
        store.put(ledger.getId(), ledger);
        if (ledger.getRequestId() != null) {
            requestIdIndex.put(ledger.getRequestId(), ledger);
        }
        return ledger;
    }

    public Optional<PointsLedger> findById(Long id) {
        return Optional.ofNullable(store.get(id));
    }

    public Optional<PointsLedger> findByRequestId(String requestId) {
        return Optional.ofNullable(requestIdIndex.get(requestId));
    }

    public List<PointsLedger> findByAccountId(Long accountId) {
        return store.values().stream()
                .filter(l -> accountId.equals(l.getAccountId()))
                .sorted((a, b) -> b.getCreateTime().compareTo(a.getCreateTime()))
                .collect(Collectors.toList());
    }

    public List<PointsLedger> findByUserId(String userId) {
        return store.values().stream()
                .filter(l -> userId.equals(l.getUserId()))
                .sorted((a, b) -> b.getCreateTime().compareTo(a.getCreateTime()))
                .collect(Collectors.toList());
    }

    public List<PointsLedger> findByOrderNo(String orderNo) {
        return store.values().stream()
                .filter(l -> orderNo.equals(l.getOrderNo()))
                .collect(Collectors.toList());
    }

    public boolean existsByRequestId(String requestId) {
        return requestIdIndex.containsKey(requestId);
    }

    public List<PointsLedger> findAll() {
        return new ArrayList<>(store.values());
    }
}
