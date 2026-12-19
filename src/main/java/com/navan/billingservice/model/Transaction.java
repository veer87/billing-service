package com.navan.billingservice.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import tools.jackson.databind.JsonNode;

@Entity
@Table(name = "transactions")
public class Transaction {

	@Id
	private UUID id;

	@Column(name = "external_id", nullable = false)
	private String externalId;

	@Column(nullable = false, length = 32)
	private String type;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(nullable = false, length = 3)
	private String currency;

	@Column(name = "occurred_at", nullable = false)
	private Instant occurredAt;

	@Column(nullable = false, precision = 19, scale = 4)
	private BigDecimal total;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(nullable = false)
	private JsonNode metadata;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@OneToMany(mappedBy = "transaction")
	@OrderBy("lineOrder ASC")
	@BatchSize(size = 100)
	private List<TransactionTaxLine> taxLines = new ArrayList<>();

	@OneToMany(mappedBy = "transaction")
	@OrderBy("lineOrder ASC")
	@BatchSize(size = 100)
	private List<TransactionFeeLine> feeLines = new ArrayList<>();

	public UUID getId() {
		return id;
	}

	public String getExternalId() {
		return externalId;
	}

	public String getType() {
		return type;
	}

	public String getCurrency() {
		return currency;
	}

	public Instant getOccurredAt() {
		return occurredAt;
	}

	public BigDecimal getTotal() {
		return total;
	}

	public JsonNode getMetadata() {
		return metadata;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

	public List<TransactionTaxLine> getTaxLines() {
		return taxLines;
	}

	public List<TransactionFeeLine> getFeeLines() {
		return feeLines;
	}

}
