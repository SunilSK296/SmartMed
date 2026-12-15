package com.smartmed.engine.os.worker;

/** Live state of one worker thread. */
public record WorkerInfo(String name, String state, String currentEventId, String currentMedicineId,
                         long processed, long failed) {
}
