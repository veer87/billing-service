package com.navan.billingservice.dto.metadata;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record HotelMetadata(
		@NotBlank String name,
		@NotNull @Valid HotelAddress address,
		@NotNull LocalDate checkIn,
		@NotNull LocalDate checkOut,
		@NotNull Integer nights,
		@NotNull BigDecimal roomRatePerNight,
		List<@Valid HotelExtra> extras) implements TransactionMetadata {
}
