package com.smartmed.consumption;

import com.smartmed.common.ApiException;
import com.smartmed.config.AppProperties;
import com.smartmed.engine.database.repository.MedicineRepository;
import com.smartmed.engine.database.service.Pages;
import com.smartmed.engine.os.events.EventResult;
import com.smartmed.engine.os.events.EventStatus;
import com.smartmed.engine.os.events.StockEvent;
import com.smartmed.engine.os.events.StockEventType;
import com.smartmed.engine.os.worker.SubmitOutcome;
import com.smartmed.inventory.StockEventService;
import com.smartmed.medicine.Medicine;
import com.smartmed.security.AuthUser;
import com.smartmed.security.Role;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.bson.Document;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ConsumptionService {

    /** @param duplicate true if the idempotency key had already been used */
    public record Result(String eventId, EventStatus status, boolean duplicate, StockEventService.Outcome outcome) { }

    private final StockEventService events;
    private final MedicineRepository medicines;
    private final MongoTemplate mongo;
    private final AppProperties props;
    private final Clock clock;

    public ConsumptionService(StockEventService events, MedicineRepository medicines, MongoTemplate mongo,
                              AppProperties props, Clock clock) {
        this.events = events;
        this.medicines = medicines;
        this.mongo = mongo;
        this.props = props;
        this.clock = clock;
    }

    /**
     * Records a consumption through the concurrency engine. {@code idempotencyKey} (header or body eventId)
     * makes client retries safe: the same key is never applied twice.
     */
    public Result record(ConsumptionRequest r, String idempotencyKey, AuthUser user) {
        Medicine m = medicines.findById(r.medicineId()).orElseThrow(() -> ApiException.notFound("Medicine", r.medicineId()));
        if (!m.active) {
            throw ApiException.unprocessable("MEDICINE_INACTIVE", "Medicine is inactive: " + m.name);
        }
        if (props.departments().stream().noneMatch(d -> d.equalsIgnoreCase(r.department().trim()))) {
            throw ApiException.badRequest("Unknown department '" + r.department() + "'. Allowed: " + props.departments());
        }
        Instant now = Instant.now(clock);
        if (r.consumedAt() != null && r.consumedAt().isAfter(now.plusSeconds(60))) {
            throw ApiException.badRequest("consumedAt must not be in the future");
        }
        String key = firstNonBlank(idempotencyKey, r.eventId());
        String eventId = key != null ? key : "consume-" + UUID.randomUUID();
        StockEvent ev = StockEvent.builder(eventId, StockEventType.CONSUMPTION, m.id, r.quantity())
                .department(canonical(r.department())).user(user.id(), user.username())
                .occurredAt(r.consumedAt() == null ? now : r.consumedAt()).build();
        StockEventService.Outcome o = events.submit(ev, true);
        boolean dup = o.submit() == SubmitOutcome.DUPLICATE;
        StockEventService.throwIfFailed(o.result());
        return new Result(eventId, o.status(), dup, o);
    }

    /**
     * Resolves a medicine by ID, code, or name (case-insensitive).
     */
    public Medicine findMedicine(String query) {
        if (query == null || query.isBlank()) {
            throw ApiException.badRequest("Medicine identifier is empty");
        }
        String q = query.trim();
        // 1. Try by MongoDB ID
        Optional<Medicine> opt = medicines.findById(q);
        if (opt.isPresent()) {
            return opt.get();
        }
        // 2. Try by exact code
        opt = medicines.findByCode(q);
        if (opt.isPresent()) {
            return opt.get();
        }
        opt = medicines.findByCode(q.toUpperCase());
        if (opt.isPresent()) {
            return opt.get();
        }
        // 3. Try by exact name
        Query nameQuery = Query.query(Criteria.where("name").regex("^" + Pattern.quote(q) + "$", "i"));
        Medicine byName = mongo.findOne(nameQuery, Medicine.class);
        if (byName != null) {
            return byName;
        }
        // 4. Try by name prefix if unique
        Query prefixQuery = Query.query(Criteria.where("name").regex("^" + Pattern.quote(q), "i"));
        List<Medicine> matches = mongo.find(prefixQuery, Medicine.class);
        if (matches.size() == 1) {
            return matches.get(0);
        }
        throw ApiException.notFound("Medicine", q);
    }

    /**
     * Processes an uploaded Excel (.xlsx) or CSV sheet of consumption events.
     * Each row is isolated so valid rows succeed even if others encounter errors.
     */
    public ConsumptionUploadResult uploadSheet(MultipartFile file, AuthUser user) {
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("Uploaded sheet is empty");
        }
        String filename = file.getOriginalFilename() != null ? file.getOriginalFilename() : "upload.csv";
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw ApiException.badRequest("Failed to read file: " + e.getMessage());
        }

        List<ExcelSheetParser.RawRow> rawRows;
        try {
            rawRows = ExcelSheetParser.parse(bytes, filename);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest(e.getMessage());
        }
        if (rawRows.isEmpty()) {
            throw ApiException.badRequest("No data rows found in the uploaded sheet");
        }

        List<ConsumptionUploadRowResult> results = new ArrayList<>();
        int successCount = 0;
        int failedCount = 0;
        long totalQty = 0;

        for (ExcelSheetParser.RawRow r : rawRows) {
            int rowNum = r.rowNumber();
            String medInput = r.medicine();
            long qty = r.quantity();
            String dept = r.department();
            Instant consumedAt = r.consumedAt();

            if (medInput == null || medInput.isBlank()) {
                results.add(new ConsumptionUploadRowResult(rowNum, medInput, null, null, qty, dept,
                        "FAILED", false, null, null, List.of(), "INVALID_ROW", "Medicine column is empty"));
                failedCount++;
                continue;
            }

            if (qty <= 0) {
                results.add(new ConsumptionUploadRowResult(rowNum, medInput, null, null, qty, dept,
                        "FAILED", false, null, null, List.of(), "INVALID_QUANTITY", "Quantity must be greater than 0"));
                failedCount++;
                continue;
            }

            if (dept == null || dept.isBlank()) {
                dept = props.departments().isEmpty() ? "General Ward" : props.departments().get(0);
            }

            Medicine m;
            try {
                m = findMedicine(medInput);
            } catch (ApiException e) {
                results.add(new ConsumptionUploadRowResult(rowNum, medInput, null, null, qty, dept,
                        "FAILED", false, null, null, List.of(), e.getCode(), e.getMessage()));
                failedCount++;
                continue;
            }

            String eventId = "upload-" + UUID.randomUUID();
            ConsumptionRequest req = new ConsumptionRequest(m.id, qty, dept, consumedAt, eventId);

            try {
                Result res = record(req, eventId, user);
                EventResult er = res.outcome().result();
                boolean success = er != null && er.isSuccess();
                if (success) {
                    successCount++;
                    totalQty += er.quantityApplied();
                    List<String> allocs = er.allocations().stream()
                            .map(a -> a.batchNumber() + " x" + a.quantity())
                            .toList();
                    results.add(new ConsumptionUploadRowResult(rowNum, medInput, m.id, m.name, qty, dept,
                            "COMPLETED", res.duplicate(), er.resultingTotal(), er.workerName(), allocs, null, null));
                } else {
                    failedCount++;
                    String errCode = er != null && er.errorCode() != null ? er.errorCode() : "PROCESSING";
                    String errMsg = er != null && er.errorMessage() != null ? er.errorMessage() : "Event not completed";
                    results.add(new ConsumptionUploadRowResult(rowNum, medInput, m.id, m.name, qty, dept,
                            "FAILED", false, null, null, List.of(), errCode, errMsg));
                }
            } catch (ApiException e) {
                failedCount++;
                results.add(new ConsumptionUploadRowResult(rowNum, medInput, m.id, m.name, qty, dept,
                        "FAILED", false, null, null, List.of(), e.getCode(), e.getMessage()));
            } catch (Exception e) {
                failedCount++;
                results.add(new ConsumptionUploadRowResult(rowNum, medInput, m.id, m.name, qty, dept,
                        "FAILED", false, null, null, List.of(), "ERROR", e.getMessage()));
            }
        }

        return new ConsumptionUploadResult(filename, rawRows.size(), successCount, failedCount, totalQty, results);
    }

    /**
     * Generates a sample CSV template for consumption upload with UTF-8 BOM so Excel opens it with proper columns.
     */
    public byte[] generateTemplate() {
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("Medicine,Quantity,Department,Date\n");
        List<Medicine> active = medicines.findByActiveTrue();
        String dept1 = props.departments().isEmpty() ? "ICU" : props.departments().get(0);
        String dept2 = props.departments().size() > 1 ? props.departments().get(1) : "Emergency";
        if (!active.isEmpty()) {
            sb.append(csvCell(active.get(0).name)).append(",10,").append(csvCell(dept1)).append(",\n");
        } else {
            sb.append("Amoxicillin 500mg,10,").append(csvCell(dept1)).append(",\n");
        }
        if (active.size() > 1) {
            sb.append(csvCell(active.get(1).name)).append(",25,").append(csvCell(dept2)).append(",\n");
        } else {
            sb.append("Paracetamol 500mg,20,").append(csvCell(dept2)).append(",\n");
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String csvCell(String s) {
        if (s == null) {
            return "";
        }
        if (!s.isEmpty() && (s.charAt(0) == '=' || s.charAt(0) == '+' || s.charAt(0) == '-' || s.charAt(0) == '@')) {
            s = "'" + s;
        }
        if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    private String canonical(String dep) {
        return props.departments().stream().filter(d -> d.equalsIgnoreCase(dep.trim())).findFirst().orElse(dep.trim());
    }

    private static String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) {
            return a.trim();
        }
        return b != null && !b.isBlank() ? b.trim() : null;
    }

    /** History. Pharmacy Staff only see their own entries (role-based data access, NFR-18). */
    public Page<ConsumptionLog> history(AuthUser viewer, String medicineId, String department, Instant from, Instant to,
                                        Pageable pageable) {
        Document f = new Document();
        if (viewer.role() == Role.PHARMACY_STAFF) {
            f.append("userId", viewer.id());
        }
        if (medicineId != null && !medicineId.isBlank()) {
            f.append("medicineId", medicineId);
        }
        if (department != null && !department.isBlank()) {
            f.append("department", department);
        }
        Pages.range(f, "consumedAt", from == null ? null : Date.from(from), to == null ? null : Date.from(to));
        return Pages.find(mongo, f, pageable, ConsumptionLog.class);
    }
}
