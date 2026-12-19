package com.smartmed.consumption;

import java.util.List;

public record ConsumptionUploadResult(
        String filename,
        int totalRows,
        int successfulRows,
        int failedRows,
        long totalQuantityRecorded,
        List<ConsumptionUploadRowResult> rows
) {
}

