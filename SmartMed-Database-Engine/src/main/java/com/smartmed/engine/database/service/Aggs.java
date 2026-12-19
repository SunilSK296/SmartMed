package com.smartmed.engine.database.service;

import java.util.ArrayList;
import java.util.List;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;

/** Runs raw aggregation pipelines through the driver (analytics, reports, consumption rates). */
public final class Aggs {

    private Aggs() {
    }

    public static List<Document> run(MongoTemplate mongo, String collection, List<Document> pipeline) {
        return mongo.getCollection(collection).aggregate(pipeline).into(new ArrayList<>());
    }

    public static long asLong(Object o) {
        return o instanceof Number n ? n.longValue() : 0L;
    }

    public static double asDouble(Object o) {
        return o instanceof Number n ? n.doubleValue() : 0.0;
    }
}
