package com.navan.billingservice.model;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "transaction_tax_lines")
public class TransactionTaxLine {

	@Id
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "transaction_id", nullable = false)
	private Transaction transaction;

	@Column(name = "line_order", nullable = false)
	private int lineOrder;

	@Column(nullable = false)
	private String name;

	@Column(precision = 12, scale = 6)
	private BigDecimal rate;

	@Column(nullable = false, precision = 19, scale = 4)
	private BigDecimal amount;

	public int getLineOrder() {
		return lineOrder;
	}

	public String getName() {
		return name;
	}

	public BigDecimal getRate() {
		return rate;
	}

	public BigDecimal getAmount() {
		return amount;
	}

}
