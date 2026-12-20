package com.navan.billingservice.repository;

import java.util.Optional;
import java.util.UUID;

import com.navan.billingservice.model.Invoice;

public interface InvoiceRepositoryCustom {

	Optional<Invoice> findFreshById(UUID id);

}
