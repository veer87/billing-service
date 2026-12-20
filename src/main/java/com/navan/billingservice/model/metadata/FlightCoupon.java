package com.navan.billingservice.model.metadata;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record FlightCoupon(
		String flightNumber,
		String carrier,
		String from,
		String to,
		Instant departure,
		Instant arrival) {
}
