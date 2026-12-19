package com.navan.billingservice.repository;

import java.math.BigDecimal;
import java.util.UUID;

import tools.jackson.databind.JsonNode;

public record LockedTransaction(
		UUID id,
		String type,
		String currency,
		BigDecimal total,
		JsonNode metadata) {
}
