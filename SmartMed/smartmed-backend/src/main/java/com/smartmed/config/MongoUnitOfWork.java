package com.smartmed.config;

import com.smartmed.engine.database.transaction.TransactionalExecutor;
import com.smartmed.engine.os.events.UnitOfWork;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * Adapter bridging the framework-free {@link UnitOfWork} port to Spring/MongoDB {@link TransactionalExecutor}.
 */
@Component
public class MongoUnitOfWork implements UnitOfWork {

    private final TransactionalExecutor executor;

    public MongoUnitOfWork(TransactionalExecutor executor) {
        this.executor = executor;
    }

    @Override
    public <T> T inTransaction(Supplier<T> work) {
        return executor.execute(work);
    }

    @Override
    public boolean isTransactional() {
        return executor.enabled();
    }
}

