package com.navan.billingservice.model.metadata;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record HotelAddress(
		String street,
		String city,
		String country,
		String postalCode) {
}
