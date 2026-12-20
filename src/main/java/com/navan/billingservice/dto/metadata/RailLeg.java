package com.navan.billingservice.dto.metadata;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record RailLeg(
		@NotBlank String origin,
		@NotBlank String destination,
		@NotNull Instant departure,
		@NotNull Instant arrival,
		String trainNumber,
		@JsonProperty("class") String travelClass) {
}
