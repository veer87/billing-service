package com.navan.billingservice.model.metadata;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record NavanFeeMetadata(
		String feeKind,
		String description,
		String relatedExternalId) implements TransactionMetadata {
}
