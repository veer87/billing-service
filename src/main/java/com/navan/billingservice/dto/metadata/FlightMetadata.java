package com.navan.billingservice.dto.metadata;

import java.math.BigDecimal;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record FlightMetadata(
		@NotBlank String origin,
		@NotBlank String destination,
		@NotNull BigDecimal fare,
		@NotEmpty List<@Valid FlightCoupon> coupons) implements TransactionMetadata {
}
