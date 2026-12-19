package com.smartmed.engine.daa.priority;

/** Quantity of one batch together with the number of days until it expires (negative = expired). */
public record BatchExpiry(long quantity, long daysToExpiry) {
}
