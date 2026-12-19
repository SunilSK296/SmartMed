package com.smartmed.engine.database.service;

import com.smartmed.engine.database.Counter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SequenceServiceTest {

    private MongoTemplate mongo;
    private SequenceService service;

    @BeforeEach
    void setUp() {
        mongo = mock(MongoTemplate.class);
        service = new SequenceService(mongo);
    }

    @Test
    void shouldReturnFirstGeneratedSequence() {
        Counter counter = new Counter();
        counter.seq = 1L;

        when(mongo.findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(Counter.class)))
                .thenReturn(counter);

        assertEquals(1L, service.next("purchase_order"));
    }

    @Test
    void shouldReturnIncrementedSequence() {
        Counter counter = new Counter();
        counter.seq = 25L;

        when(mongo.findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(Counter.class)))
                .thenReturn(counter);

        assertEquals(25L, service.next("purchase_order"));
    }

    @Test
    void shouldReturnOneWhenMongoReturnsNull() {
        when(mongo.findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(Counter.class)))
                .thenReturn(null);

        assertEquals(1L, service.next("receipt"));
    }

    @Test
    void shouldExecuteMongoAtomicIncrement() {
        Counter counter = new Counter();
        counter.seq = 2L;

        when(mongo.findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(Counter.class)))
                .thenReturn(counter);

        service.next("purchase_order");

        verify(mongo).findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(Counter.class));
    }
}
