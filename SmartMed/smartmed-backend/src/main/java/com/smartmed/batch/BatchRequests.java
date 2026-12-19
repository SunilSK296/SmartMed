package com.smartmed.batch;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

public final class BatchRequests {
    private BatchRequests() {
    }

    public record Create(@NotBlank String medicineId, @NotBlank @Size(max = 60) String batchNumber, String supplierId,
                         @Min(1) long quantity, @NotNull @Future LocalDate expiryDate,
                         @Size(max = 120) String eventId) { }

    public record Update(@Size(max = 60) String batchNumber, String supplierId, LocalDate expiryDate, Long quantity,
                         @Size(max = 200) String reason, Long version) { }
}
