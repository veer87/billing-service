package com.navan.billingservice.dto.metadata;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record RailMetadata(
		@NotEmpty List<@Valid RailLeg> legs) implements TransactionMetadata {
}
