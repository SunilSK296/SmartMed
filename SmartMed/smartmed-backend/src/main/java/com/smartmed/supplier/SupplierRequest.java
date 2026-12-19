package com.smartmed.supplier;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SupplierRequest(@NotBlank @Size(max = 120) String name, @Size(max = 100) String contactPerson,
                              @Email @Size(max = 120) String email, @Size(max = 40) String phone,
                              @Size(max = 300) String address, @Min(0) int leadTimeDays, Boolean active, Long version) {
}
