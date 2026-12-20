package com.navan.billingservice.model.metadata;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record RailLeg(
		String origin,
		String destination,
		Instant departure,
		Instant arrival,
		String trainNumber,
		@JsonProperty("class") String travelClass) {
}
