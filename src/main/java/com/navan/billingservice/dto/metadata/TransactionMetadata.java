package com.navan.billingservice.dto.metadata;

public sealed interface TransactionMetadata
		permits FlightMetadata, HotelMetadata, RailMetadata, NavanFeeMetadata {
}
