package com.navan.billingservice.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.navan.billingservice.dto.metadata.TransactionMetadata;

public record UpdateTransactionRequest(
		String currency,
		Instant occurredAt,
		BigDecimal total,
		List<TaxLineRequest> taxLines,
		List<FeeLineRequest> feeLines,
		TransactionMetadata metadata,
		boolean currencyPresent,
		boolean occurredAtPresent,
		boolean totalPresent,
		boolean taxLinesPresent,
		boolean feeLinesPresent,
		boolean metadataPresent) {
}
