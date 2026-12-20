package com.navan.billingservice.repository;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.navan.billingservice.model.Invoice;

import jakarta.persistence.EntityGraph;
import jakarta.persistence.EntityManager;

public class InvoiceRepositoryCustomImpl implements InvoiceRepositoryCustom {

	private static final String FETCH_GRAPH = "jakarta.persistence.fetchgraph";

	private final EntityManager entityManager;

	public InvoiceRepositoryCustomImpl(EntityManager entityManager) {
		this.entityManager = entityManager;
	}

	@Override
	public Optional<Invoice> findFreshById(UUID id) {
		entityManager.flush();
		entityManager.clear();
		EntityGraph<Invoice> snapshots = entityManager.createEntityGraph(Invoice.class);
		snapshots.addAttributeNodes("snapshots");
		Invoice invoice = entityManager.find(Invoice.class, id, Map.of(FETCH_GRAPH, snapshots));
		return Optional.ofNullable(invoice);
	}

}
