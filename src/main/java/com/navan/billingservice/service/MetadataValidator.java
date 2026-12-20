package com.navan.billingservice.service;

import java.util.Set;

import org.springframework.stereotype.Component;

import com.navan.billingservice.dto.metadata.FlightCoupon;
import com.navan.billingservice.dto.metadata.FlightMetadata;
import com.navan.billingservice.dto.metadata.HotelExtra;
import com.navan.billingservice.dto.metadata.HotelMetadata;
import com.navan.billingservice.dto.metadata.NavanFeeMetadata;
import com.navan.billingservice.dto.metadata.RailLeg;
import com.navan.billingservice.dto.metadata.RailMetadata;
import com.navan.billingservice.dto.metadata.TransactionMetadata;
import com.navan.billingservice.exception.InvalidTransactionException;

import jakarta.validation.Validator;

@Component
public class MetadataValidator {

	private static final Set<String> FEE_KINDS = Set.of("trip_fee", "agent_call_fee");

	private final Validator validator;

	public MetadataValidator(Validator validator) {
		this.validator = validator;
	}

	public com.navan.billingservice.model.metadata.TransactionMetadata toModel(String type, TransactionMetadata metadata) {
		if (metadata == null) {
			throw new InvalidTransactionException("metadata is empty");
		}
		if (!matches(type, metadata)) {
			throw new InvalidTransactionException("unknown type");
		}
		return switch (metadata) {
			case FlightMetadata flight -> {
				rejectInvalid(flight);
				yield flight(flight);
			}
			case HotelMetadata hotel -> {
				rejectInvalid(hotel);
				yield hotel(hotel);
			}
			case RailMetadata rail -> {
				rejectInvalid(rail);
				yield rail(rail);
			}
			case NavanFeeMetadata fee -> {
				rejectInvalid(fee);
				yield fee(fee);
			}
		};
	}

	private <T> void rejectInvalid(T value) {
		if (!validator.validate(value).isEmpty()) {
			throw new InvalidTransactionException("metadata is invalid");
		}
	}

	private boolean matches(String type, TransactionMetadata metadata) {
		return switch (type) {
			case "flight" -> metadata instanceof FlightMetadata;
			case "hotel" -> metadata instanceof HotelMetadata;
			case "rail" -> metadata instanceof RailMetadata;
			case "navan_fee" -> metadata instanceof NavanFeeMetadata;
			default -> false;
		};
	}

	private com.navan.billingservice.model.metadata.FlightMetadata flight(FlightMetadata request) {
		return new com.navan.billingservice.model.metadata.FlightMetadata(
				request.origin(),
				request.destination(),
				MoneyRules.money(request.fare()),
				request.coupons().stream().map(this::coupon).toList());
	}

	private com.navan.billingservice.model.metadata.FlightCoupon coupon(FlightCoupon request) {
		return new com.navan.billingservice.model.metadata.FlightCoupon(
				request.flightNumber(),
				request.carrier(),
				request.from(),
				request.to(),
				request.departure(),
				request.arrival());
	}

	private com.navan.billingservice.model.metadata.HotelMetadata hotel(HotelMetadata request) {
		return new com.navan.billingservice.model.metadata.HotelMetadata(
				request.name(),
				new com.navan.billingservice.model.metadata.HotelAddress(
						request.address().street(),
						request.address().city(),
						request.address().country(),
						request.address().postalCode()),
				request.checkIn(),
				request.checkOut(),
				request.nights(),
				MoneyRules.money(request.roomRatePerNight()),
				request.extras() == null ? null : request.extras().stream().map(this::extra).toList());
	}

	private com.navan.billingservice.model.metadata.HotelExtra extra(HotelExtra request) {
		return new com.navan.billingservice.model.metadata.HotelExtra(
				request.name(),
				request.amount() == null ? null : MoneyRules.money(request.amount()));
	}

	private com.navan.billingservice.model.metadata.RailMetadata rail(RailMetadata request) {
		return new com.navan.billingservice.model.metadata.RailMetadata(
				request.legs().stream().map(this::leg).toList());
	}

	private com.navan.billingservice.model.metadata.RailLeg leg(RailLeg request) {
		return new com.navan.billingservice.model.metadata.RailLeg(
				request.origin(),
				request.destination(),
				request.departure(),
				request.arrival(),
				request.trainNumber(),
				request.travelClass());
	}

	private com.navan.billingservice.model.metadata.NavanFeeMetadata fee(NavanFeeMetadata request) {
		if (!FEE_KINDS.contains(request.feeKind())) {
			throw new InvalidTransactionException("unknown fee_kind");
		}
		return new com.navan.billingservice.model.metadata.NavanFeeMetadata(
				request.feeKind(),
				request.description(),
				request.relatedExternalId());
	}

}
