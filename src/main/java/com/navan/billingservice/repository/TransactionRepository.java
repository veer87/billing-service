package com.navan.billingservice.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import com.navan.billingservice.model.Transaction;

public interface TransactionRepository extends JpaRepository<Transaction, UUID> {

	@EntityGraph(attributePaths = { "taxLines", "feeLines" })
	@Override
	Optional<Transaction> findById(UUID id);

	List<Transaction> findByIdIn(Collection<UUID> ids);

}
