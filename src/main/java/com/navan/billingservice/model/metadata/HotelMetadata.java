package com.navan.billingservice.model.metadata;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record HotelMetadata(
		String name,
		HotelAddress address,
		LocalDate checkIn,
		LocalDate checkOut,
		Integer nights,
		BigDecimal roomRatePerNight,
		List<HotelExtra> extras) implements TransactionMetadata {
}
