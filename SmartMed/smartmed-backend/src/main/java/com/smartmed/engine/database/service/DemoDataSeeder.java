package com.smartmed.engine.database.service;

import com.smartmed.audit.AuditService;
import com.smartmed.batch.StockBatch;
import com.smartmed.config.AppProperties;
import com.smartmed.consumption.ConsumptionAllocation;
import com.smartmed.consumption.ConsumptionLog;
import com.smartmed.engine.daa.priority.Criticality;
import com.smartmed.inventory.InventoryMonitorService;
import com.smartmed.medicine.Medicine;
import com.smartmed.medicine.MedicineType;
import com.smartmed.purchaseorder.PurchaseOrderRequest;
import com.smartmed.purchaseorder.PurchaseOrderService;
import com.smartmed.restock.ReorderTask;
import com.smartmed.restock.RestockService;
import com.smartmed.restock.TaskStatus;
import com.smartmed.security.AuthUser;
import com.smartmed.security.Role;
import com.smartmed.supplier.Supplier;
import com.smartmed.users.User;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * <b>DEMONSTRATION DATA GENERATOR</b> (enabled with {@code SEED_ENABLED=true}; {@code SEED_RESET=true} wipes and
 * recreates everything). Creates demo users, 10 categories, 4 suppliers, 24 medicines with batches chosen to produce
 * every alert type, 30 days of consumption history across 7 departments, and (through the real monitor) the restock
 * tasks with different priority scores. All generated records are flagged {@code demo=true}.
 */
@Component
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(DemoDataSeeder.class);

    /** Documented DEV-ONLY credentials. Never use these outside a local demo. */
    static final String[][] USERS = {
            {"staff", "Staff@12345", "PHARMACY_STAFF", "Asha Kulkarni (DEMO)", "Outpatient"},
            {"inventory", "Inventory@12345", "INVENTORY_MANAGER", "Ravi Patil (DEMO)", "Central Store"},
            {"manager", "Manager@12345", "PHARMACY_MANAGER", "Dr. Meera Joshi (DEMO)", "Pharmacy"}};

    static final String[] TYPES = {"Analgesic / Antipyretic", "Antibiotic", "Antidiabetic", "Cardiovascular",
            "Gastrointestinal", "Respiratory", "Rehydration", "Endocrine", "Anti-inflammatory", "Vitamin / Supplement"};

    static final String[][] SUPPLIERS = {
            {"MediSupply Pharma (DEMO)", "Anil Rao", "orders@medisupply.example", "+91 80 5550 0101", "Bengaluru", "3"},
            {"HealthFirst Distributors (DEMO)", "Sunita Shah", "sales@healthfirst.example", "+91 20 5550 0202", "Pune", "5"},
            {"CarePlus Wholesale (DEMO)", "Imran Khan", "supply@careplus.example", "+91 832 5550 0303", "Hubballi", "2"},
            {"LifeLine Biologics (DEMO)", "Dr. P. Menon", "cold-chain@lifeline.example", "+91 44 5550 0404", "Chennai", "7"}};

    /** code, name, generic, typeIdx, form, strength, unit, reorder, critical, criticality, unitCost, supplierIdx, dailyRate */
    record Spec(String code, String name, String generic, int type, String form, String strength, String unit,
                long reorder, long critical, Criticality crit, double cost, int supplier, double rate, long[][] batches) { }

    static final List<Spec> SPECS = List.of(
            new Spec("PCM", "Paracetamol 500mg", "Paracetamol", 0, "Tablet", "500mg", "tablets", 500, 200, Criticality.HIGH, 0.6, 0, 90, new long[][]{{350, 20}, {900, 150}, {800, 300}}),
            new Spec("AMX", "Amoxicillin 500mg", "Amoxicillin", 1, "Capsule", "500mg", "capsules", 300, 120, Criticality.HIGH, 2.4, 1, 45, new long[][]{{160, 12}, {90, 200}}),
            new Spec("MET", "Metformin 500mg", "Metformin", 2, "Tablet", "500mg", "tablets", 400, 150, Criticality.MEDIUM, 0.9, 0, 50, new long[][]{{260, 180}}),
            new Spec("INS", "Insulin Regular 100IU/ml", "Human insulin", 7, "Vial", "100IU/ml", "vials", 80, 30, Criticality.CRITICAL, 410, 3, 12, new long[][]{{22, 60}}),
            new Spec("CFX", "Cefixime 200mg", "Cefixime", 1, "Tablet", "200mg", "tablets", 200, 80, Criticality.HIGH, 6.5, 1, 25, new long[][]{{60, 90}}),
            new Spec("AZI", "Azithromycin 500mg", "Azithromycin", 1, "Tablet", "500mg", "tablets", 150, 60, Criticality.HIGH, 14, 1, 20, new long[][]{{400, 240}}),
            new Spec("PAN", "Pantoprazole 40mg", "Pantoprazole", 4, "Tablet", "40mg", "tablets", 250, 100, Criticality.MEDIUM, 1.8, 2, 30, new long[][]{{180, 120}}),
            new Spec("AML", "Amlodipine 5mg", "Amlodipine", 3, "Tablet", "5mg", "tablets", 300, 100, Criticality.MEDIUM, 0.7, 0, 28, new long[][]{{1200, 300}}),
            new Spec("SAL", "Salbutamol Inhaler 100mcg", "Salbutamol", 5, "Inhaler", "100mcg", "inhalers", 100, 40, Criticality.CRITICAL, 95, 2, 14, new long[][]{{0, 100}}),
            new Spec("ORS", "ORS Sachet", "Oral rehydration salts", 6, "Sachet", "20.5g", "sachets", 600, 250, Criticality.HIGH, 4, 2, 70, new long[][]{{420, 5}, {300, 200}}),
            new Spec("IBU", "Ibuprofen 400mg", "Ibuprofen", 8, "Tablet", "400mg", "tablets", 350, 140, Criticality.MEDIUM, 0.8, 0, 38, new long[][]{{500, 200}}),
            new Spec("ATO", "Atorvastatin 20mg", "Atorvastatin", 3, "Tablet", "20mg", "tablets", 250, 100, Criticality.LOW, 3.1, 1, 22, new long[][]{{1000, 400}}),
            new Spec("OMP", "Omeprazole 20mg", "Omeprazole", 4, "Capsule", "20mg", "capsules", 300, 120, Criticality.MEDIUM, 1.2, 2, 33, new long[][]{{95, 150}}),
            new Spec("CTR", "Ceftriaxone 1g Injection", "Ceftriaxone", 1, "Injection", "1g", "vials", 200, 80, Criticality.CRITICAL, 38, 1, 30, new long[][]{{140, 150}}),
            new Spec("CIP", "Ciprofloxacin 500mg", "Ciprofloxacin", 1, "Tablet", "500mg", "tablets", 250, 100, Criticality.MEDIUM, 2.2, 0, 18, new long[][]{{600, 260}}),
            new Spec("LOS", "Losartan 50mg", "Losartan", 3, "Tablet", "50mg", "tablets", 300, 100, Criticality.MEDIUM, 1.1, 0, 26, new long[][]{{250, 200}}),
            new Spec("CET", "Cetirizine 10mg", "Cetirizine", 5, "Tablet", "10mg", "tablets", 200, 80, Criticality.LOW, 0.5, 2, 15, new long[][]{{150, -3}, {260, 220}}),
            new Spec("DIC", "Diclofenac 50mg", "Diclofenac", 8, "Tablet", "50mg", "tablets", 250, 100, Criticality.MEDIUM, 0.9, 0, 20, new long[][]{{900, 320}}),
            new Spec("OND", "Ondansetron 4mg", "Ondansetron", 4, "Tablet", "4mg", "tablets", 150, 60, Criticality.HIGH, 3.4, 1, 17, new long[][]{{70, 100}}),
            new Spec("FUR", "Furosemide 40mg", "Furosemide", 3, "Tablet", "40mg", "tablets", 200, 80, Criticality.HIGH, 0.6, 0, 24, new long[][]{{500, 280}}),
            new Spec("HEP", "Heparin 5000IU Injection", "Heparin", 3, "Injection", "5000IU", "vials", 120, 50, Criticality.CRITICAL, 120, 3, 16, new long[][]{{110, 40}}),
            new Spec("DEX", "Dexamethasone 4mg Injection", "Dexamethasone", 8, "Injection", "4mg", "ampoules", 150, 60, Criticality.HIGH, 9, 1, 14, new long[][]{{600, 200}}),
            new Spec("VTC", "Vitamin C 500mg", "Ascorbic acid", 9, "Tablet", "500mg", "tablets", 300, 100, Criticality.LOW, 0.4, 2, 10, new long[][]{{800, 25}}),
            new Spec("ASP", "Aspirin 75mg", "Aspirin", 3, "Tablet", "75mg", "tablets", 400, 150, Criticality.MEDIUM, 0.3, 0, 32, new long[][]{{2000, 300}}));

    private static final List<String> COLLECTIONS = List.of("medicine_types", "medicines", "users", "stock_batches",
            "consumption_log", "consumption_allocations", "low_stock_alerts", "reorder_tasks", "suppliers", "purchase_orders",
            "purchase_order_items", "stock_receipts", "audit_log", "stock_events", "notifications", "counters", "revoked_tokens");

    private final MongoTemplate mongo;
    private final PasswordEncoder encoder;
    private final InventoryMonitorService monitor;
    private final RestockService restock;
    private final PurchaseOrderService orders;
    private final AuditService audit;
    private final AppProperties props;
    private final Clock clock;

    public DemoDataSeeder(MongoTemplate mongo, PasswordEncoder encoder, InventoryMonitorService monitor,
                          RestockService restock, PurchaseOrderService orders, AuditService audit, AppProperties props,
                          Clock clock) {
        this.mongo = mongo;
        this.encoder = encoder;
        this.monitor = monitor;
        this.restock = restock;
        this.orders = orders;
        this.audit = audit;
        this.props = props;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!props.seed().enabled()) {
            return;
        }
        if (props.seed().reset()) {
            LOG.warn("SEED_RESET=true: wiping all SmartMed collections");
            COLLECTIONS.forEach(c -> mongo.remove(new Query(), c));
            restock.rebuildHeap();
        } else if (mongo.count(new Query(), Medicine.class) > 0) {
            LOG.info("Demo data already present - skipping seed (use SEED_RESET=true to regenerate)");
            ensureUsers();
            return;
        }
        seed();
    }

    private void ensureUsers() {
        if (mongo.count(new Query(), User.class) == 0) {
            createUsers();
        }
    }

    private List<User> createUsers() {
        List<User> out = new ArrayList<>();
        for (String[] u : USERS) {
            User x = new User();
            x.username = u[0];
            x.email = u[0] + "@smartmed.local";
            x.passwordHash = encoder.encode(u[1]);
            x.role = Role.valueOf(u[2]);
            x.fullName = u[3];
            x.department = u[4];
            x.demo = true;
            x.createdAt = Instant.now(clock);
            out.add(mongo.insert(x));
        }
        return out;
    }

    void seed() {
        long t0 = System.currentTimeMillis();
        Random rnd = new Random(20260611L);                         // deterministic demo data
        LocalDate today = LocalDate.now(clock);
        List<User> users = createUsers();
        User staff = users.get(0);

        List<MedicineType> types = new ArrayList<>();
        for (String t : TYPES) {
            MedicineType mt = new MedicineType();
            mt.name = t;
            mt.description = "DEMO category";
            mt.createdAt = Instant.now(clock);
            types.add(mongo.insert(mt));
        }
        List<Supplier> suppliers = new ArrayList<>();
        for (String[] s : SUPPLIERS) {
            Supplier sp = new Supplier();
            sp.name = s[0];
            sp.contactPerson = s[1];
            sp.email = s[2];
            sp.phone = s[3];
            sp.address = s[4];
            sp.leadTimeDays = Integer.parseInt(s[5]);
            sp.demo = true;
            sp.createdAt = Instant.now(clock);
            suppliers.add(mongo.insert(sp));
        }

        List<ConsumptionLog> logs = new ArrayList<>();
        List<ConsumptionAllocation> allocs = new ArrayList<>();
        List<StockBatch> allocBatch = new ArrayList<>();      // parallel to allocs: the batch each allocation drew from
        int historyDays = props.seed().historyDays();
        int eventNo = 0;
        for (Spec s : SPECS) {
            Medicine m = new Medicine();
            m.code = s.code();
            m.name = s.name();
            m.genericName = s.generic();
            m.typeId = types.get(s.type()).id;
            m.form = s.form();
            m.strength = s.strength();
            m.unit = s.unit();
            m.reorderLevel = s.reorder();
            m.criticalLevel = s.critical();
            m.criticality = s.crit();
            m.unitCost = s.cost();
            m.preferredSupplierId = suppliers.get(s.supplier()).id;
            m.demo = true;
            m.createdAt = Instant.now(clock);
            m.updatedAt = m.createdAt;
            m.createdBy = "seed";
            m.avgDailyConsumption = s.rate();
            m = mongo.insert(m);
            final String medId = m.id;

            List<StockBatch> batches = new ArrayList<>();
            long total = 0;
            int n = 1;
            for (long[] b : s.batches()) {
                StockBatch sb = new StockBatch();
                sb.medicineId = medId;
                sb.batchNumber = s.code() + "-" + today.getYear() + "-" + String.format("%02d", n++);
                sb.supplierId = suppliers.get(s.supplier()).id;
                sb.quantity = b[0];
                sb.initialQuantity = b[0];
                sb.expiryDate = today.plusDays(b[1]);
                sb.receivedDate = today.minusDays(historyDays + 5L);
                sb.demo = true;
                sb.createdAt = Instant.now(clock);
                sb.updatedAt = sb.createdAt;
                batches.add(sb);
                total += b[0];
            }
            // history: events spread over the past days, drawn from unexpired batches
            List<StockBatch> usable = batches.stream().filter(b -> !b.expiryDate.isBefore(today)).toList();
            if (!usable.isEmpty()) {
                for (int d = historyDays; d >= 1; d--) {
                    int events = 1 + rnd.nextInt(3);
                    for (int e = 0; e < events; e++) {
                        long qty = Math.max(1, Math.round(s.rate() / events * (0.6 + rnd.nextDouble() * 0.8)));
                        StockBatch from = usable.get(rnd.nextInt(usable.size()));
                        from.initialQuantity += qty;                   // initial = current + consumed from this batch
                        ConsumptionLog l = new ConsumptionLog();
                        l.eventId = "seed-" + (++eventNo);
                        l.medicineId = m.id;
                        l.medicineName = m.name;
                        l.quantity = qty;
                        l.department = props.departments().get(rnd.nextInt(props.departments().size()));
                        l.userId = staff.id;
                        l.username = staff.username;
                        l.consumedAt = Instant.now(clock).minus(d, ChronoUnit.DAYS).minus(rnd.nextInt(600), ChronoUnit.MINUTES);
                        l.recordedAt = l.consumedAt;
                        l.allocationCount = 1;
                        l.demo = true;
                        logs.add(l);
                        ConsumptionAllocation a = new ConsumptionAllocation();
                        a.eventId = l.eventId;
                        a.medicineId = m.id;
                        a.batchNumber = from.batchNumber;
                        a.quantity = qty;
                        a.expiryDate = from.expiryDate;
                        a.demo = true;
                        allocs.add(a);
                        allocBatch.add(from);
                    }
                }
            }
            for (StockBatch sb : batches) {
                mongo.insert(sb);                                  // id is populated on the same instance
            }
            mongo.updateFirst(Query.query(Criteria.where("_id").is(medId)),
                    new Update().set("totalQuantity", total), Medicine.class);
        }
        for (int i = 0; i < allocs.size(); i++) {
            allocs.get(i).batchId = allocBatch.get(i).id;
        }
        mongo.insert(logs, ConsumptionLog.class);
        mongo.insert(allocs, ConsumptionAllocation.class);

        audit.logAs("seed", "seed", "SYSTEM", "DEMO_DATA_GENERATED", "System", null, null, null,
                Map.of("medicines", SPECS.size(), "consumptionEvents", logs.size(), "note", "All records flagged demo=true"));
        monitor.evaluateAll();
        seedProcurementFlow(users.get(1), suppliers);
        LOG.info("DEMO DATA generated in {} ms: {} medicines, {} consumption events, {} restock tasks, {} users",
                System.currentTimeMillis() - t0, SPECS.size(), logs.size(),
                mongo.count(new Query(), ReorderTask.class), users.size());
    }

    /** Approves the second most urgent task and orders it, so "stock receipt" has an order to receive against. */
    private void seedProcurementFlow(User inventory, List<Supplier> suppliers) {
        List<ReorderTask> queue = restock.priorityQueue();
        if (queue.size() < 2) {
            return;
        }
        AuthUser inv = new AuthUser(inventory.id, inventory.username, inventory.fullName, inventory.role);
        ReorderTask t = queue.get(1);
        restock.approve(t.id, "DEMO: approved by seed", inv);
        Medicine med = mongo.findById(t.medicineId, Medicine.class);
        String supplierId = med != null && med.preferredSupplierId != null ? med.preferredSupplierId : suppliers.get(0).id;
        var detail = orders.create(new PurchaseOrderRequest(supplierId, null, "DEMO purchase order", t.id,
                List.of(new PurchaseOrderRequest.Item(t.medicineId, Math.max(1, t.suggestedQuantity), 0))));
        orders.send(detail.order().id);
        if (restock.get(t.id).status != TaskStatus.ORDERED) {
            LOG.warn("Seed: task {} was not moved to ORDERED", t.id);
        }
    }
}
