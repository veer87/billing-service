package com.navan.billingservice.repository;

import java.math.BigDecimal;
import java.time.Instant;

import com.navan.billingservice.model.metadata.TransactionMetadata;

public record TransactionColumnUpdate(
		String currency,
		Instant occurredAt,
		BigDecimal total,
		TransactionMetadata metadata,
		boolean currencyPresent,
		boolean occurredAtPresent,
		boolean totalPresent,
		boolean metadataPresent,
		boolean touchUpdatedAt,
		Instant updatedAt) {
}
