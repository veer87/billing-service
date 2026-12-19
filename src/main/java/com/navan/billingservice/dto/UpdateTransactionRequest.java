package com.navan.billingservice.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import tools.jackson.databind.JsonNode;

public record UpdateTransactionRequest(
		String currency,
		Instant occurredAt,
		BigDecimal total,
		List<TaxLineRequest> taxLines,
		List<FeeLineRequest> feeLines,
		JsonNode metadata,
		boolean currencyPresent,
		boolean occurredAtPresent,
		boolean totalPresent,
		boolean taxLinesPresent,
		boolean feeLinesPresent,
		boolean metadataPresent) {
}
