package com.navan.billingservice.model.metadata;

import java.math.BigDecimal;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record FlightMetadata(
		String origin,
		String destination,
		BigDecimal fare,
		List<FlightCoupon> coupons) implements TransactionMetadata {
}
