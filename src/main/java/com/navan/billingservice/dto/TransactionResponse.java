package com.navan.billingservice.dto;

import java.math.BigDecimal;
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
				ScaledMoney.currency(transaction.getCurrency()),
				transaction.getOccurredAt(),
				ScaledMoney.amount(transaction.getTotal()),
				transaction.getTaxLines().stream().map(TaxLineResponse::from).toList(),
				transaction.getFeeLines().stream().map(FeeLineResponse::from).toList(),
				ScaledMoney.metadata(transaction.getType(), transaction.getMetadata()),
				transaction.getCreatedAt(),
				transaction.getUpdatedAt());
	}

}
