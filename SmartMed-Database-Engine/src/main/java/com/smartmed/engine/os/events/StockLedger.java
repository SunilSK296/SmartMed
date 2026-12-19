package com.smartmed.engine.os.events;

/**
 * Port implemented by the database engine (E3). Applies one event to the persistent stock.
 *
 * <p>Contract: <b>idempotent per {@code eventId}</b> - applying the same event twice (for example
 * after a crash between "stock updated" and "event marked completed") must not change the stock a
 * second time and must return the original result. The engine guarantees that at most one thread
 * calls {@code apply} for a given medicine at a time (see {@code MedicineLockManager}).</p>
 */
public interface StockLedger {

    LedgerResult apply(StockEvent event);
}
