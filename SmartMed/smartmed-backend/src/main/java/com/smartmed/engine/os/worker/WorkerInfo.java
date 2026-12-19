package com.smartmed.engine.os.worker;

public record WorkerInfo(String name, String state, String currentEventId, String currentMedicineId,
                         long processed, long failed) {
}
