package com.navan.billingservice.dto;

import java.util.List;
import java.util.UUID;

public record CreateInvoiceRequest(UUID transactionId, List<UUID> transactionIds) {
}
