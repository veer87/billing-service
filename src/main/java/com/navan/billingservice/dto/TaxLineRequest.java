package com.navan.billingservice.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record TaxLineRequest(
		@NotBlank @Size(max = 255) String name,
		BigDecimal rate,
		@NotNull BigDecimal amount) {
}
