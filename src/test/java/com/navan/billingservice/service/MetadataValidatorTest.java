package com.navan.billingservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.navan.billingservice.dto.metadata.FlightCoupon;
import com.navan.billingservice.dto.metadata.FlightMetadata;
import com.navan.billingservice.dto.metadata.HotelAddress;
import com.navan.billingservice.dto.metadata.HotelExtra;
import com.navan.billingservice.dto.metadata.HotelMetadata;
import com.navan.billingservice.dto.metadata.NavanFeeMetadata;
import com.navan.billingservice.dto.metadata.RailLeg;
import com.navan.billingservice.dto.metadata.RailMetadata;
import com.navan.billingservice.exception.InvalidTransactionException;

import jakarta.validation.Validation;
import jakarta.validation.Validator;

class MetadataValidatorTest {

	private static Validator constraints;

	private final MetadataValidator validator = new MetadataValidator(constraints);

	@BeforeAll
	static void setUpValidator() {
		constraints = Validation.buildDefaultValidatorFactory().getValidator();
	}

	@Test
	void mapsEachMetadataType() {
		var flight = (com.navan.billingservice.model.metadata.FlightMetadata) validator.toModel("flight", flight());
		assertThat(flight.origin()).isEqualTo("DUB");
		assertThat(flight.fare()).isEqualTo(new BigDecimal("180.00"));
		assertThat(flight.coupons()).singleElement().satisfies(coupon -> assertThat(coupon.flightNumber()).isEqualTo("EI152"));

		var hotel = (com.navan.billingservice.model.metadata.HotelMetadata) validator.toModel("hotel", hotel(null));
		assertThat(hotel.address().city()).isEqualTo("Dublin");
		assertThat(hotel.roomRatePerNight()).isEqualTo(new BigDecimal("99.90"));
		assertThat(hotel.extras()).isNull();

		var withExtra = (com.navan.billingservice.model.metadata.HotelMetadata) validator.toModel(
				"hotel",
				hotel(List.of(new HotelExtra("Breakfast", null))));
		assertThat(withExtra.extras()).singleElement().satisfies(extra -> {
			assertThat(extra.name()).isEqualTo("Breakfast");
			assertThat(extra.amount()).isNull();
		});

		var rail = (com.navan.billingservice.model.metadata.RailMetadata) validator.toModel("rail", rail());
		assertThat(rail.legs()).singleElement().satisfies(leg -> assertThat(leg.travelClass()).isEqualTo("first"));

		var fee = (com.navan.billingservice.model.metadata.NavanFeeMetadata) validator.toModel(
				"navan_fee",
				new NavanFeeMetadata("agent_call_fee", "Call", "flt-1"));
		assertThat(fee.feeKind()).isEqualTo("agent_call_fee");
		assertThat(fee.relatedExternalId()).isEqualTo("flt-1");
	}

	@Test
	void rejectsMissingMismatchedAndInvalidMetadata() {
		assertThatThrownBy(() -> validator.toModel("flight", null))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("metadata is empty");
		assertThatThrownBy(() -> validator.toModel("hotel", flight()))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("unknown type");
		assertThatThrownBy(() -> validator.toModel("car", flight()))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("unknown type");
		assertThatThrownBy(() -> validator.toModel("flight", new FlightMetadata("", "LHR", new BigDecimal("1.00"), List.of(coupon()))))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("metadata is invalid");
		assertThatThrownBy(() -> validator.toModel("navan_fee", new NavanFeeMetadata("other", "Call", null)))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("unknown fee_kind");
	}

	private static FlightMetadata flight() {
		return new FlightMetadata("DUB", "LHR", new BigDecimal("180.00"), List.of(coupon()));
	}

	private static FlightCoupon coupon() {
		return new FlightCoupon(
				"EI152",
				"EI",
				"DUB",
				"LHR",
				Instant.parse("2026-03-15T07:40:00Z"),
				Instant.parse("2026-03-15T09:05:00Z"));
	}

	private static HotelMetadata hotel(List<HotelExtra> extras) {
		return new HotelMetadata(
				"The Shelbourne",
				new HotelAddress("27 St Stephen's Green", "Dublin", "IE", null),
				LocalDate.parse("2026-04-01"),
				LocalDate.parse("2026-04-03"),
				2,
				new BigDecimal("99.9"),
				extras);
	}

	private static RailMetadata rail() {
		return new RailMetadata(List.of(new RailLeg(
				"DUB",
				"Cork",
				Instant.parse("2026-05-01T08:00:00Z"),
				Instant.parse("2026-05-01T10:30:00Z"),
				"IE201",
				"first")));
	}

}
