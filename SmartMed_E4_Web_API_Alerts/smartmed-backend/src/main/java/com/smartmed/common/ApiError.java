package com.smartmed.common;

import java.time.Instant;
import java.util.List;

/** Uniform JSON error body. */
public record ApiError(Instant timestamp, int status, String error, String code, String message, String path,
                       List<String> details) {
}
