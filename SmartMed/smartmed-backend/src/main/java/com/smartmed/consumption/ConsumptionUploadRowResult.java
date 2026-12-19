package com.smartmed.consumption;

import java.util.List;

public record ConsumptionUploadRowResult(
        int rowNumber,
        String medicineInput,
        String medicineId,
        String medicineName,
        long quantity,
        String department,
        String status,
        boolean duplicate,
        Long resultingTotal,
        String worker,
        List<String> allocations,
        String errorCode,
        String errorMessage
) {
}

