package com.smartmed.consumption;

import java.util.List;

/** Summary and itemized results of an uploaded consumption Excel or CSV sheet. */
public record ConsumptionUploadResult(
        String filename,
        int totalRows,
        int successfulRows,
        int failedRows,
        long totalQuantityRecorded,
        List<ConsumptionUploadRowResult> rows
) {
}

