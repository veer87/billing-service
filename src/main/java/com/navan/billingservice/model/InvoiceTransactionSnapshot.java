package com.navan.billingservice.model;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import tools.jackson.databind.JsonNode;

@Entity
@Table(name = "invoice_transaction_snapshots")
public class InvoiceTransactionSnapshot {

	@Id
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "invoice_id", nullable = false)
	private Invoice invoice;

	@Column(name = "transaction_id", nullable = false)
	private UUID transactionId;

	@Column(nullable = false)
	private int position;

	@Column(nullable = false, length = 32)
	private String type;

	@Column(nullable = false, precision = 19, scale = 4)
	private BigDecimal total;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(nullable = false)
	private JsonNode metadata;

	@OneToMany(mappedBy = "snapshot")
	@OrderBy("lineOrder ASC")
	@BatchSize(size = 50)
	private List<InvoiceTaxLine> taxLines = new ArrayList<>();

	@OneToMany(mappedBy = "snapshot")
	@OrderBy("lineOrder ASC")
	@BatchSize(size = 50)
	private List<InvoiceFeeLine> feeLines = new ArrayList<>();

	public UUID getId() {
		return id;
	}

	public UUID getTransactionId() {
		return transactionId;
	}

	public int getPosition() {
		return position;
	}

	public String getType() {
		return type;
	}

	public BigDecimal getTotal() {
		return total;
	}

	public JsonNode getMetadata() {
		return metadata;
	}

	public List<InvoiceTaxLine> getTaxLines() {
		return taxLines;
	}

	public List<InvoiceFeeLine> getFeeLines() {
		return feeLines;
	}

}
