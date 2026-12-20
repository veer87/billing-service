package com.navan.billingservice.dto.metadata;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonInclude;

import jakarta.validation.constraints.NotBlank;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record HotelExtra(
		@NotBlank String name,
		BigDecimal amount) {
}
