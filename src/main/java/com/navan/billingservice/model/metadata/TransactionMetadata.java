package com.navan.billingservice.model.metadata;

public sealed interface TransactionMetadata
		permits FlightMetadata, HotelMetadata, RailMetadata, NavanFeeMetadata {
}
