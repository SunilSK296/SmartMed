package com.smartmed.consumption;

import java.util.List;

/** Result of a single row processed from an uploaded consumption sheet. */
public record ConsumptionUploadRowResult(
        int rowNumber,
        String medicineInput,
        String medicineId,
        String medicineName,
        long quantity,
        String department,
        String status, // "COMPLETED" or "FAILED"
        boolean duplicate,
        Long resultingTotal,
        String worker,
        List<String> allocations,
        String errorCode,
        String errorMessage
) {
}

