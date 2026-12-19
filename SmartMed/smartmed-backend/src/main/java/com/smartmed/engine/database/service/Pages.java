package com.smartmed.engine.database.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import java.util.regex.Pattern;
import org.bson.Document;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.BasicQuery;
import org.springframework.data.support.PageableExecutionUtils;

public final class Pages {
    private Pages() {
    }

    public static <T> Page<T> find(MongoTemplate mongo, Document filter, Pageable pageable, Class<T> type) {
        BasicQuery q = new BasicQuery(filter);
        List<T> rows = mongo.find(q.with(pageable), type);
        return PageableExecutionUtils.getPage(rows, pageable, () -> mongo.count(new BasicQuery(filter), type));
    }

    public static Document contains(String text) {
        return new Document("$regex", Pattern.quote(text.trim())).append("$options", "i");
    }

    public static Date date(LocalDate d) {
        return Date.from(d.atStartOfDay(ZoneId.systemDefault()).toInstant());
    }

    public static Date date(Instant i) {
        return Date.from(i);
    }

    public static void range(Document filter, String field, Date from, Date to) {
        if (from == null && to == null) {
            return;
        }
        Document r = new Document();
        if (from != null) {
            r.append("$gte", from);
        }
        if (to != null) {
            r.append("$lte", to);
        }
        filter.append(field, r);
    }
}
