package com.navan.billingservice.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.navan.billingservice.model.Transaction;

import tools.jackson.databind.JsonNode;

public record TransactionResponse(
		UUID id,
		String type,
		String externalId,
		String currency,
		Instant occurredAt,
		BigDecimal total,
		List<TaxLineResponse> taxLines,
		List<FeeLineResponse> feeLines,
		JsonNode metadata,
		Instant createdAt,
		Instant updatedAt) {

	public static TransactionResponse from(Transaction transaction) {
		return new TransactionResponse(
				transaction.getId(),
				transaction.getType(),
				transaction.getExternalId(),
				transaction.getCurrency().trim(),
				transaction.getOccurredAt(),
				money(transaction.getTotal()),
				transaction.getTaxLines().stream().map(TaxLineResponse::from).toList(),
				transaction.getFeeLines().stream().map(FeeLineResponse::from).toList(),
				transaction.getMetadata(),
				transaction.getCreatedAt(),
				transaction.getUpdatedAt());
	}

	private static BigDecimal money(BigDecimal value) {
		return value.setScale(2, RoundingMode.HALF_UP);
	}

}
