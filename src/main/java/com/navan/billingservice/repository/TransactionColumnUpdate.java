package com.navan.billingservice.repository;

import java.math.BigDecimal;
import java.time.Instant;

import tools.jackson.databind.JsonNode;

public record TransactionColumnUpdate(
		String currency,
		Instant occurredAt,
		BigDecimal total,
		JsonNode metadata,
		boolean currencyPresent,
		boolean occurredAtPresent,
		boolean totalPresent,
		boolean metadataPresent,
		boolean touchUpdatedAt,
		Instant updatedAt) {
}
