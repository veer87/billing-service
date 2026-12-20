package com.navan.billingservice.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

class ScaledMoneyTest {

	private final JsonMapper mapper = JsonMapper.builder().build();

	@Test
	void amountAndCurrencyNormalizeValues() {
		assertThat(ScaledMoney.amount(new BigDecimal("10.5"))).isEqualTo(new BigDecimal("10.50"));
		assertThat(ScaledMoney.currency(" eur ")).isEqualTo("EUR");
	}

	@Test
	void metadataLeavesNonObjectsAndOtherTypesAlone() {
		assertThat(ScaledMoney.metadata("flight", null)).isNull();
		JsonNode text = mapper.getNodeFactory().stringNode("flight");
		assertThat(ScaledMoney.metadata("flight", text)).isSameAs(text);

		ObjectNode rail = mapper.createObjectNode().put("origin", "DUB");
		assertThat(ScaledMoney.metadata("rail", rail).get("origin").asString()).isEqualTo("DUB");
	}

	@Test
	void metadataScalesFlightFareAndHotelAmounts() {
		ObjectNode flight = mapper.createObjectNode();
		flight.put("fare", new BigDecimal("180.5"));
		flight.put("origin", "DUB");
		JsonNode scaledFlight = ScaledMoney.metadata("flight", flight);
		assertThat(scaledFlight.get("fare").decimalValue()).isEqualByComparingTo("180.50");
		assertThat(scaledFlight.get("origin").asString()).isEqualTo("DUB");

		ObjectNode skippedFare = mapper.createObjectNode().put("fare", "180");
		assertThat(ScaledMoney.metadata("flight", skippedFare).get("fare").asString()).isEqualTo("180");

		ObjectNode hotel = mapper.createObjectNode();
		hotel.put("room_rate_per_night", new BigDecimal("99.5"));
		var extras = hotel.putArray("extras");
		extras.addObject().put("name", "Breakfast").put("amount", new BigDecimal("15.5"));
		extras.add("skipped");
		extras.addObject().put("name", "Parking");
		JsonNode scaledHotel = ScaledMoney.metadata("hotel", hotel);
		assertThat(scaledHotel.get("room_rate_per_night").decimalValue()).isEqualByComparingTo("99.50");
		assertThat(scaledHotel.get("extras").get(0).get("amount").decimalValue()).isEqualByComparingTo("15.50");
		assertThat(scaledHotel.get("extras").get(2).has("amount")).isFalse();

		ObjectNode withoutExtras = mapper.createObjectNode().put("room_rate_per_night", new BigDecimal("10"));
		withoutExtras.put("extras", "none");
		assertThat(ScaledMoney.metadata("hotel", withoutExtras).get("room_rate_per_night").decimalValue())
				.isEqualByComparingTo("10.00");
	}

}
