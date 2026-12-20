package com.navan.billingservice.dto.metadata;

import com.fasterxml.jackson.annotation.JsonInclude;

import jakarta.validation.constraints.NotBlank;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record HotelAddress(
		@NotBlank String street,
		@NotBlank String city,
		@NotBlank String country,
		String postalCode) {
}
