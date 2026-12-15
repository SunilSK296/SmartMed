package com.smartmed.medicine;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record MedicineTypeRequest(@NotBlank @Size(max = 80) String name, @Size(max = 300) String description,
                                  Boolean active) {
}
