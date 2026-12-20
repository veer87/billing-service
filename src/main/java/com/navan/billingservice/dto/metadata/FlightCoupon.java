package com.navan.billingservice.dto.metadata;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record FlightCoupon(
		@NotBlank String flightNumber,
		String carrier,
		@NotBlank String from,
		@NotBlank String to,
		@NotNull Instant departure,
		@NotNull Instant arrival) {
}
