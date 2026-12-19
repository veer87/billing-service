package com.navan.billingservice.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

public record CreateTransactionRequest(
		@NotBlank @Size(max = 32) String type,
		@NotBlank @Size(max = 255) String externalId,
		@NotBlank @Size(min = 3, max = 3) String currency,
		@NotNull Instant occurredAt,
		@NotNull BigDecimal total,
		@NotNull List<@Valid TaxLineRequest> taxLines,
		@NotNull List<@Valid FeeLineRequest> feeLines,
		@NotNull JsonNode metadata) {
}
