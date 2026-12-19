package com.smartmed.engine.database.transaction;

import java.util.function.Supplier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class TransactionalExecutor {
    private final TransactionTemplate template;

    public TransactionalExecutor(ObjectProvider<MongoTransactionManager> manager) {
        MongoTransactionManager m = manager.getIfAvailable();
        this.template = m == null ? null : new TransactionTemplate(m);
    }

    public boolean enabled() {
        return template != null;
    }

    public <T> T execute(Supplier<T> work) {
        if (template == null) {
            return work.get();
        }
        return template.execute(status -> work.get());
    }
}
