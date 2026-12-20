package com.navan.billingservice.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.navan.billingservice.dto.metadata.FlightMetadata;
import com.navan.billingservice.dto.metadata.HotelMetadata;
import com.navan.billingservice.dto.metadata.NavanFeeMetadata;
import com.navan.billingservice.dto.metadata.RailMetadata;
import com.navan.billingservice.exception.InvalidTransactionException;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

class MetadataDocumentsTest {

	private final ObjectMapper mapper = JsonMapper.builder()
			.findAndAddModules()
			.propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
			.enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
			.build();

	private final MetadataDocuments documents = new MetadataDocuments(mapper);

	@Test
	void knownTypes() {
		assertThat(MetadataDocuments.known("flight")).isTrue();
		assertThat(MetadataDocuments.known("hotel")).isTrue();
		assertThat(MetadataDocuments.known("rail")).isTrue();
		assertThat(MetadataDocuments.known("navan_fee")).isTrue();
		assertThat(MetadataDocuments.known("car")).isFalse();
	}

	@Test
	void readsEachMetadataType() {
		FlightMetadata flight = (FlightMetadata) documents.read("flight", json("""
				{
				  "origin": "DUB",
				  "destination": "LHR",
				  "fare": 180.00,
				  "coupons": [{
				    "flight_number": "EI152",
				    "carrier": "EI",
				    "from": "DUB",
				    "to": "LHR",
				    "departure": "2026-03-15T07:40:00Z",
				    "arrival": "2026-03-15T09:05:00Z"
				  }]
				}
				"""));
		assertThat(flight.origin()).isEqualTo("DUB");
		assertThat(flight.coupons()).hasSize(1);
		assertThat(flight.coupons().get(0).flightNumber()).isEqualTo("EI152");

		HotelMetadata hotel = (HotelMetadata) documents.read("hotel", json("""
				{
				  "name": "The Shelbourne",
				  "address": { "street": "27 St Stephen's Green", "city": "Dublin", "country": "IE", "postal_code": "D02" },
				  "check_in": "2026-04-01",
				  "check_out": "2026-04-03",
				  "nights": 2,
				  "room_rate_per_night": 220.00,
				  "extras": [{ "name": "Breakfast", "amount": 15.00 }, { "name": "Parking" }]
				}
				"""));
		assertThat(hotel.nights()).isEqualTo(2);
		assertThat(hotel.address().postalCode()).isEqualTo("D02");
		assertThat(hotel.extras()).hasSize(2);

		RailMetadata rail = (RailMetadata) documents.read("rail", json("""
				{
				  "legs": [{
				    "origin": "DUB",
				    "destination": "Cork",
				    "departure": "2026-05-01T08:00:00Z",
				    "arrival": "2026-05-01T10:30:00Z",
				    "train_number": "IE201",
				    "class": "first"
				  }]
				}
				"""));
		assertThat(rail.legs()).hasSize(1);
		assertThat(rail.legs().get(0).travelClass()).isEqualTo("first");

		NavanFeeMetadata fee = (NavanFeeMetadata) documents.read("navan_fee", json("""
				{ "fee_kind": "trip_fee", "description": "Support", "related_external_id": "flt-1" }
				"""));
		assertThat(fee.feeKind()).isEqualTo("trip_fee");
		assertThat(fee.relatedExternalId()).isEqualTo("flt-1");
	}

	@Test
	void rejectsEmptyUnknownAndMalformedMetadata() {
		assertThatThrownBy(() -> documents.read("car", json("{}")))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("unknown type");
		assertThatThrownBy(() -> documents.read("flight", null))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("metadata is empty");
		assertThatThrownBy(() -> documents.read("flight", json("null")))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("metadata is empty");
		assertThatThrownBy(() -> documents.read("flight", json("[]")))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("metadata is empty");
		assertThatThrownBy(() -> documents.read("flight", json("{}")))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("metadata is empty");
		assertThatThrownBy(() -> documents.read("flight", json("""
				{ "origin": "DUB", "destination": "LHR", "fare": 1, "coupons": [], "seat": "1A" }
				""")))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("seat is unknown");
		assertThatThrownBy(() -> documents.read("flight", json("""
				{ "origin": "DUB", "destination": "LHR", "fare": 1, "coupons": [{ "flight_number": "EI", "from": "DUB", "to": "LHR", "departure": "2026-03-15T07:40:00Z", "arrival": "2026-03-15T09:05:00Z", "seat": "1A" }] }
				""")))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("seat is unknown");
		assertThatThrownBy(() -> documents.read("hotel", json("""
				{
				  "name": "Inn",
				  "address": { "street": "1", "city": "Dublin", "country": "IE", "region": "Leinster" },
				  "check_in": "2026-04-01",
				  "check_out": "2026-04-02",
				  "nights": 1,
				  "room_rate_per_night": 10
				}
				""")))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("region is unknown");
		assertThatThrownBy(() -> documents.read("hotel", json("""
				{
				  "name": "Inn",
				  "address": { "street": "1", "city": "Dublin", "country": "IE" },
				  "check_in": "2026-04-01",
				  "check_out": "2026-04-02",
				  "nights": 1.5,
				  "room_rate_per_night": 10
				}
				""")))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("nights is required");
		assertThatThrownBy(() -> documents.read("hotel", json("""
				{
				  "name": "Inn",
				  "address": { "street": "1", "city": "Dublin", "country": "IE" },
				  "check_in": "2026-04-01",
				  "check_out": "2026-04-02",
				  "nights": 1,
				  "room_rate_per_night": 10,
				  "extras": [{ "name": "Breakfast", "note": "late" }]
				}
				""")))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("note is unknown");
		assertThatThrownBy(() -> documents.read("rail", json("""
				{ "legs": [{ "origin": "A", "destination": "B", "departure": "2026-05-01T08:00:00Z", "arrival": "2026-05-01T09:00:00Z", "coach": "1" }] }
				""")))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("coach is unknown");
		assertThatThrownBy(() -> documents.read("navan_fee", json("{ \"fee_kind\": \"trip_fee\", \"note\": \"x\" }")))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("note is unknown");
		assertThatThrownBy(() -> documents.read("flight", json("""
				{ "origin": "DUB", "destination": "LHR", "fare": "nope", "coupons": [] }
				""")))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("metadata is invalid");
		assertThatThrownBy(() -> documents.read("flight", json("""
				{ "origin": "DUB", "destination": "LHR", "fare": 1, "coupons": {} }
				""")))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("metadata is invalid");
		assertThatThrownBy(() -> documents.read("hotel", json("""
				{
				  "name": "Inn",
				  "address": "Dublin",
				  "check_in": "2026-04-01",
				  "check_out": "2026-04-02",
				  "nights": 1,
				  "room_rate_per_night": 10
				}
				""")))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("metadata is invalid");
	}

	private JsonNode json(String body) {
		return mapper.readTree(body);
	}

}
