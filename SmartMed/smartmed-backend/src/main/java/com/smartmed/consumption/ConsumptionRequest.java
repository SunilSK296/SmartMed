package com.smartmed.consumption;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public record ConsumptionRequest(@NotBlank String medicineId, @Min(1) long quantity, @NotBlank @Size(max = 60) String department,
                                 Instant consumedAt, @Size(max = 120) String eventId) {
}
