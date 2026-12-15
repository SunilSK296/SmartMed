package com.smartmed.medicine;

import com.smartmed.engine.daa.priority.Criticality;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** Create/update payload of a medicine master record. {@code version} enables optimistic locking on update. */
public record MedicineRequest(
        @NotBlank @Size(max = 40) String code,
        @NotBlank @Size(max = 120) String name,
        @Size(max = 120) String genericName,
        String typeId,
        @Size(max = 40) String form,
        @Size(max = 40) String strength,
        @Size(max = 20) String unit,
        @Min(0) long reorderLevel,
        @Min(0) long criticalLevel,
        Criticality criticality,
        @PositiveOrZero double unitCost,
        String preferredSupplierId,
        Boolean active,
        Long version) {
}
