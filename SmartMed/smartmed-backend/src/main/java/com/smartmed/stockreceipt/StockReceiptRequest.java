package com.smartmed.stockreceipt;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

/** Delivery of ordered stock. {@code idempotencyKey} makes a retried request safe. */
public record StockReceiptRequest(@NotBlank String purchaseOrderId, @Size(max = 80) String idempotencyKey,
                                  @NotEmpty @Valid List<Line> lines) {

    public record Line(@NotBlank String medicineId, @NotBlank @Size(max = 60) String batchNumber, @Min(1) long quantity,
                       @NotNull @Future LocalDate expiryDate) { }
}
