package com.navan.billingservice.dto.metadata;

import com.fasterxml.jackson.annotation.JsonInclude;

import jakarta.validation.constraints.NotBlank;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record NavanFeeMetadata(
		@NotBlank String feeKind,
		String description,
		String relatedExternalId) implements TransactionMetadata {
}
