package com.navan.billingservice.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import com.navan.billingservice.model.Invoice;

public interface InvoiceRepository extends JpaRepository<Invoice, UUID>, InvoiceRepositoryCustom {

	@EntityGraph(attributePaths = "snapshots")
	@Override
	Optional<Invoice> findById(UUID id);

	@EntityGraph(attributePaths = "snapshots")
	List<Invoice> findByIdIn(Collection<UUID> ids);

}
