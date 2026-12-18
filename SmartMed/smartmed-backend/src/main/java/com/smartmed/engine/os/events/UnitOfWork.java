package com.smartmed.engine.os.events;

import java.util.function.Supplier;

/**
 * JDK-only port for executing a batch of work in an atomic database transaction when supported.
 */
public interface UnitOfWork {

    <T> T inTransaction(Supplier<T> work);

    boolean isTransactional();

    UnitOfWork NONE = new UnitOfWork() {
        @Override
        public <T> T inTransaction(Supplier<T> work) {
            return work.get();
        }

        @Override
        public boolean isTransactional() {
            return false;
        }
    };
}

