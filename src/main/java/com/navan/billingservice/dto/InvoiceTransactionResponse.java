package com.navan.billingservice.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import tools.jackson.databind.JsonNode;

public record InvoiceTransactionResponse(
		UUID transactionId,
		int position,
		String type,
		BigDecimal total,
		List<TaxLineResponse> taxLines,
		List<FeeLineResponse> feeLines,
		JsonNode metadata) {
}
