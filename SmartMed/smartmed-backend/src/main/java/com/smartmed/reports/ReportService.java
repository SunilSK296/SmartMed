package com.smartmed.reports;

import com.smartmed.batch.StockBatch;
import com.smartmed.engine.database.service.Aggs;
import com.smartmed.medicine.Medicine;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bson.Document;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

/** Medicine-wise and department-wise consumption reports and the stock report, exportable as CSV and PDF (FR-19). */
@Service
public class ReportService {

    public record Row(String key, String label, long quantity, long events) { }

    public record ConsumptionReport(Instant from, Instant to, long totalQuantity, long totalEvents, List<Row> byMedicine,
                                    List<Row> byDepartment) { }

    public record StockRow(String code, String name, long total, long usable, long expired, long reorderLevel,
                           long criticalLevel, String status, LocalDate nextExpiry) { }

    public record StockReport(Instant generatedAt, List<StockRow> rows) { }

    private final MongoTemplate mongo;
    private final Clock clock;

    public ReportService(MongoTemplate mongo, Clock clock) {
        this.mongo = mongo;
        this.clock = clock;
    }

    public ConsumptionReport consumption(Instant from, Instant to) {
        Instant end = to == null ? Instant.now(clock) : to;
        Instant start = from == null ? end.minus(30, ChronoUnit.DAYS) : from;
        Document match = new Document("$match", new Document("consumedAt",
                new Document("$gte", Date.from(start)).append("$lte", Date.from(end))));
        List<Row> byMed = rows(Aggs.run(mongo, "consumption_log", List.of(match,
                new Document("$group", new Document("_id", "$medicineId").append("label", new Document("$first", "$medicineName"))
                        .append("q", new Document("$sum", "$quantity")).append("n", new Document("$sum", 1))),
                new Document("$sort", new Document("q", -1)))));
        List<Row> byDep = rows(Aggs.run(mongo, "consumption_log", List.of(match,
                new Document("$group", new Document("_id", "$department").append("label", new Document("$first", "$department"))
                        .append("q", new Document("$sum", "$quantity")).append("n", new Document("$sum", 1))),
                new Document("$sort", new Document("q", -1)))));
        long q = byMed.stream().mapToLong(Row::quantity).sum();
        long n = byMed.stream().mapToLong(Row::events).sum();
        return new ConsumptionReport(start, end, q, n, byMed, byDep);
    }

    private static List<Row> rows(List<Document> docs) {
        List<Row> out = new ArrayList<>();
        for (Document d : docs) {
            out.add(new Row(String.valueOf(d.get("_id")), String.valueOf(d.get("label")), Aggs.asLong(d.get("q")),
                    Aggs.asLong(d.get("n"))));
        }
        return out;
    }

    public StockReport stock() {
        LocalDate today = LocalDate.now(clock);
        Map<String, long[]> usable = new HashMap<>();             // medicineId -> {usable, expired}
        Map<String, LocalDate> nextExpiry = new HashMap<>();
        int page = 0;
        List<StockBatch> bs;
        do {
            bs = mongo.find(Query.query(Criteria.where("quantity").gt(0))
                    .with(PageRequest.of(page++, 2000, Sort.by("_id"))), StockBatch.class);
            for (StockBatch b : bs) {
                long[] a = usable.computeIfAbsent(b.medicineId, k -> new long[2]);
                if (b.expiryDate.isBefore(today)) {
                    a[1] += b.quantity;
                } else {
                    a[0] += b.quantity;
                    nextExpiry.merge(b.medicineId, b.expiryDate, (x, y) -> x.isBefore(y) ? x : y);
                }
            }
        } while (bs.size() == 2000);
        List<StockRow> rows = new ArrayList<>();
        for (Medicine m : mongo.find(Query.query(Criteria.where("active").is(true)).with(Sort.by("name")), Medicine.class)) {
            long[] a = usable.getOrDefault(m.id, new long[2]);
            String status = a[0] <= 0 ? "OUT" : a[0] <= m.criticalLevel ? "CRITICAL" : a[0] <= m.reorderLevel ? "LOW" : "OK";
            rows.add(new StockRow(m.code, m.name, m.totalQuantity, a[0], a[1], m.reorderLevel, m.criticalLevel, status,
                    nextExpiry.get(m.id)));
        }
        return new StockReport(Instant.now(clock), rows);
    }

    // ------------------------------------------------------------------ exports

    public byte[] consumptionCsv(ConsumptionReport r) {
        CsvWriter c = new CsvWriter();
        c.row("SmartMed consumption report", r.from(), r.to());
        c.row("Total quantity", r.totalQuantity(), "Total events", r.totalEvents());
        c.row();
        c.row("MEDICINE-WISE");
        c.row("Medicine", "Quantity", "Events");
        r.byMedicine().forEach(x -> c.row(x.label(), x.quantity(), x.events()));
        c.row();
        c.row("DEPARTMENT-WISE");
        c.row("Department", "Quantity", "Events");
        r.byDepartment().forEach(x -> c.row(x.label(), x.quantity(), x.events()));
        return c.bytes();
    }

    public byte[] consumptionPdf(ConsumptionReport r) {
        SimplePdfWriter w = new SimplePdfWriter("SmartMed - Consumption report");
        w.line("Period: " + r.from() + "  ->  " + r.to()).line("Total quantity: " + r.totalQuantity()
                + "   Total events: " + r.totalEvents()).blank();
        w.heading("Medicine-wise consumption");
        w.table(List.of("Medicine", "Quantity", "Events"),
                r.byMedicine().stream().map(x -> List.of(x.label(), String.valueOf(x.quantity()), String.valueOf(x.events()))).toList(),
                new int[]{50, 12, 10});
        w.blank().heading("Department-wise consumption");
        w.table(List.of("Department", "Quantity", "Events"),
                r.byDepartment().stream().map(x -> List.of(x.label(), String.valueOf(x.quantity()), String.valueOf(x.events()))).toList(),
                new int[]{30, 12, 10});
        return w.build();
    }

    public byte[] stockCsv(StockReport r) {
        CsvWriter c = new CsvWriter();
        c.row("Code", "Medicine", "Total", "Usable", "Expired", "Reorder level", "Critical level", "Status", "Next expiry");
        r.rows().forEach(x -> c.row(x.code(), x.name(), x.total(), x.usable(), x.expired(), x.reorderLevel(),
                x.criticalLevel(), x.status(), x.nextExpiry()));
        return c.bytes();
    }

    public byte[] stockPdf(StockReport r) {
        SimplePdfWriter w = new SimplePdfWriter("SmartMed - Stock report (" + r.generatedAt() + ")");
        w.table(List.of("Code", "Medicine", "Total", "Usable", "Expired", "Reorder", "Critical", "Status", "Next expiry"),
                r.rows().stream().map(x -> List.of(x.code(), x.name(), String.valueOf(x.total()), String.valueOf(x.usable()),
                        String.valueOf(x.expired()), String.valueOf(x.reorderLevel()), String.valueOf(x.criticalLevel()),
                        x.status(), x.nextExpiry() == null ? "-" : x.nextExpiry().toString())).toList(),
                new int[]{12, 32, 8, 8, 8, 8, 8, 9, 11});
        return w.build();
    }
}
