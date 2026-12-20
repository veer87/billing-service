package com.navan.billingservice.model.metadata;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record RailMetadata(
		List<RailLeg> legs) implements TransactionMetadata {
}
