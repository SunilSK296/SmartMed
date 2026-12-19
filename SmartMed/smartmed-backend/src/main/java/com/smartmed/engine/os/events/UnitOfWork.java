package com.smartmed.engine.os.events;

import java.util.function.Supplier;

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

