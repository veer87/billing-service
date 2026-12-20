package com.navan.billingservice.model.metadata;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record HotelExtra(
		String name,
		BigDecimal amount) {
}
