package com.smartmed.batch;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** Request payloads of the batch API. */
public final class BatchRequests {

    private BatchRequests() {
    }

    /** New stock batch (processed as a RECEIPT event by the concurrency engine). */
    public record Create(@NotBlank String medicineId, @NotBlank @Size(max = 60) String batchNumber, String supplierId,
                         @Min(1) long quantity, @NotNull @Future LocalDate expiryDate,
                         @Size(max = 120) String eventId) { }

    /**
     * Update of a batch. Metadata is changed under optimistic locking ({@code version}); a different
     * {@code quantity} is applied as an ADJUSTMENT event (audited, serialised with consumption).
     */
    public record Update(@Size(max = 60) String batchNumber, String supplierId, LocalDate expiryDate, Long quantity,
                         @Size(max = 200) String reason, Long version) { }
}
