package com.navan.billingservice.repository;

import java.math.BigDecimal;
import java.util.UUID;

public record SnapshotTaxLineRow(UUID snapshotId, int lineOrder, String name, BigDecimal rate, BigDecimal amount) {
}
