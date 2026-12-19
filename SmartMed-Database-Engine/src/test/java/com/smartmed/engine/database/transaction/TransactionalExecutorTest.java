package com.smartmed.engine.database.transaction;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TransactionalExecutorTest {

    @Test
    void shouldDisableTransactionsWhenManagerIsUnavailable() {
        ObjectProvider<MongoTransactionManager> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);

        TransactionalExecutor executor = new TransactionalExecutor(provider);

        assertFalse(executor.enabled());
    }

    @Test
    void shouldExecuteWorkDirectlyWithoutTransactionManager() {
        ObjectProvider<MongoTransactionManager> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);

        TransactionalExecutor executor = new TransactionalExecutor(provider);
        AtomicInteger counter = new AtomicInteger();

        String result = executor.execute(() -> {
            counter.incrementAndGet();
            return "completed";
        });

        assertEquals("completed", result);
        assertEquals(1, counter.get());
    }

    @Test
    void shouldPropagateExceptionWithoutTransactionManager() {
        ObjectProvider<MongoTransactionManager> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);

        TransactionalExecutor executor = new TransactionalExecutor(provider);

        assertThrows(IllegalStateException.class, () ->
            executor.execute(() -> {
                throw new IllegalStateException("Test failure");
            }));
    }

    @Test
    void shouldEnableTransactionsWhenManagerIsAvailable() {
        ObjectProvider<MongoTransactionManager> provider = mock(ObjectProvider.class);
        MongoTransactionManager manager = mock(MongoTransactionManager.class);

        when(provider.getIfAvailable()).thenReturn(manager);

        TransactionalExecutor executor = new TransactionalExecutor(provider);

        assertTrue(executor.enabled());
    }

    @Test
    void shouldExecuteWorkThroughTransactionTemplate() {
        ObjectProvider<MongoTransactionManager> provider = mock(ObjectProvider.class);
        MongoTransactionManager manager = mock(MongoTransactionManager.class);

        when(provider.getIfAvailable()).thenReturn(manager);
        when(manager.getTransaction(any(TransactionDefinition.class)))
            .thenReturn(new SimpleTransactionStatus());

        TransactionalExecutor executor = new TransactionalExecutor(provider);

        String result = executor.execute(() -> "transaction-completed");

        assertEquals("transaction-completed", result);
        verify(manager).getTransaction(any(TransactionDefinition.class));
        verify(manager).commit(any());
    }
}
