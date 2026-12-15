package com.smartmed.purchaseorder;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

public record PurchaseOrderRequest(@NotBlank String supplierId, LocalDate expectedDate, @Size(max = 300) String notes,
                                   String taskId, @NotEmpty @Valid List<Item> items) {

    public record Item(@NotBlank String medicineId, @Min(1) long quantity, @PositiveOrZero double unitCost) { }
}
