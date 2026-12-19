
package com.smartmed.engine.database.service;

import com.smartmed.batch.StockBatch;
import com.smartmed.config.AppProperties;
import com.smartmed.consumption.ConsumptionAllocation;
import com.smartmed.consumption.ConsumptionLog;
import com.smartmed.engine.daa.priority.Criticality;
import com.smartmed.medicine.Medicine;
import com.smartmed.medicine.MedicineType;
import com.smartmed.security.Role;
import com.smartmed.supplier.Supplier;
import com.smartmed.users.User;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;
import org.springframework.security.crypto.password.PasswordEncoder;

@Component
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger LOG =
            LoggerFactory.getLogger(DemoDataSeeder.class);

    private final MongoTemplate mongo;
    private final PasswordEncoder encoder;
    private final AppProperties props;
    private final Clock clock;

    public DemoDataSeeder(
            MongoTemplate mongo,
            PasswordEncoder encoder,
            AppProperties props,
            Clock clock) {
        this.mongo = mongo;
        this.encoder = encoder;
        this.props = props;
        this.clock = clock;
    }

    private record Spec(
            String code,
            String name,
            String generic,
            int type,
            String form,
            String strength,
            String unit,
            long reorder,
            long critical,
            Criticality crit,
            double cost,
            int supplier,
            double rate,
            long[][] batches) {}

    private static final String[][] USERS = {
        {"staff", "Staff@12345", "PHARMACY_STAFF",
                "Asha Kulkarni (DEMO)", "Outpatient"},
        {"inventory", "Inventory@12345", "INVENTORY_MANAGER",
                "Ravi Patil (DEMO)", "Central Store"},
        {"manager", "Manager@12345", "PHARMACY_MANAGER",
                "Dr. Meera Joshi (DEMO)", "Pharmacy"}
    };

    private static final String[] TYPES = {
        "Analgesic / Antipyretic",
        "Antibiotic",
        "Antidiabetic",
        "Cardiovascular",
        "Gastrointestinal",
        "Respiratory",
        "Rehydration",
        "Endocrine",
        "Anti-inflammatory",
        "Vitamin / Supplement"
    };

    private static final String[][] SUPPLIERS = {
        {"MediSupply Pharma (DEMO)", "Anil Rao",
                "orders@medisupply.example", "+91 80 5550 0101",
                "Bengaluru", "3"},
        {"HealthFirst Distributors (DEMO)", "Sunita Shah",
                "sales@healthfirst.example", "+91 20 5550 0202",
                "Pune", "5"},
        {"CarePlus Wholesale (DEMO)", "Imran Khan",
                "supply@careplus.example", "+91 832 5550 0303",
                "Hubballi", "2"},
        {"LifeLine Biologics (DEMO)", "Dr. P. Menon",
                "cold-chain@lifeline.example", "+91 44 5550 0404",
                "Chennai", "7"}
    };

    private static final List<Spec> SPECS = List.of(
        new Spec("PCM", "Paracetamol 500mg", "Paracetamol", 0,
            "Tablet", "500mg", "tablets", 500, 200,
            Criticality.HIGH, 0.6, 0, 90,
            new long[][]{{350, 20}, {900, 150}, {800, 300}}),

        new Spec("AMX", "Amoxicillin 500mg", "Amoxicillin", 1,
            "Capsule", "500mg", "capsules", 300, 120,
            Criticality.HIGH, 2.4, 1, 45,
            new long[][]{{160, 12}, {90, 200}}),

        new Spec("MET", "Metformin 500mg", "Metformin", 2,
            "Tablet", "500mg", "tablets", 400, 150,
            Criticality.MEDIUM, 0.9, 0, 50,
            new long[][]{{260, 180}}),

        new Spec("INS", "Insulin Regular 100IU/ml", "Human insulin", 7,
            "Vial", "100IU/ml", "vials", 80, 30,
            Criticality.CRITICAL, 410, 3, 12,
            new long[][]{{22, 60}}),

        new Spec("CFX", "Cefixime 200mg", "Cefixime", 1,
            "Tablet", "200mg", "tablets", 200, 80,
            Criticality.HIGH, 6.5, 1, 25,
            new long[][]{{60, 90}}),

        new Spec("AZI", "Azithromycin 500mg", "Azithromycin", 1,
            "Tablet", "500mg", "tablets", 150, 60,
            Criticality.HIGH, 14, 1, 20,
            new long[][]{{400, 240}}),

        new Spec("PAN", "Pantoprazole 40mg", "Pantoprazole", 4,
            "Tablet", "40mg", "tablets", 250, 100,
            Criticality.MEDIUM, 1.8, 2, 30,
            new long[][]{{180, 120}}),

        new Spec("AML", "Amlodipine 5mg", "Amlodipine", 3,
            "Tablet", "5mg", "tablets", 300, 100,
            Criticality.MEDIUM, 0.7, 0, 28,
            new long[][]{{1200, 300}}),

        new Spec("SAL", "Salbutamol Inhaler 100mcg", "Salbutamol", 5,
            "Inhaler", "100mcg", "inhalers", 100, 40,
            Criticality.CRITICAL, 95, 2, 14,
            new long[][]{{0, 100}}),

        new Spec("ORS", "ORS Sachet", "Oral rehydration salts", 6,
            "Sachet", "20.5g", "sachets", 600, 250,
            Criticality.HIGH, 4, 2, 70,
            new long[][]{{420, 5}, {300, 200}}),

        new Spec("IBU", "Ibuprofen 400mg", "Ibuprofen", 8,
            "Tablet", "400mg", "tablets", 350, 140,
            Criticality.MEDIUM, 0.8, 0, 38,
            new long[][]{{500, 200}}),

        new Spec("ATO", "Atorvastatin 20mg", "Atorvastatin", 3,
            "Tablet", "20mg", "tablets", 250, 100,
            Criticality.LOW, 3.1, 1, 22,
            new long[][]{{1000, 400}}),

        new Spec("OMP", "Omeprazole 20mg", "Omeprazole", 4,
            "Capsule", "20mg", "capsules", 300, 120,
            Criticality.MEDIUM, 1.2, 2, 33,
            new long[][]{{95, 150}}),

        new Spec("CTR", "Ceftriaxone 1g Injection", "Ceftriaxone", 1,
            "Injection", "1g", "vials", 200, 80,
            Criticality.CRITICAL, 38, 1, 30,
            new long[][]{{140, 150}}),

        new Spec("CIP", "Ciprofloxacin 500mg", "Ciprofloxacin", 1,
            "Tablet", "500mg", "tablets", 250, 100,
            Criticality.MEDIUM, 2.2, 0, 18,
            new long[][]{{600, 260}}),

        new Spec("LOS", "Losartan 50mg", "Losartan", 3,
            "Tablet", "50mg", "tablets", 300, 100,
            Criticality.MEDIUM, 1.1, 0, 26,
            new long[][]{{250, 200}}),

        new Spec("CET", "Cetirizine 10mg", "Cetirizine", 5,
            "Tablet", "10mg", "tablets", 200, 80,
            Criticality.LOW, 0.5, 2, 15,
            new long[][]{{150, -3}, {260, 220}}),

        new Spec("DIC", "Diclofenac 50mg", "Diclofenac", 8,
            "Tablet", "50mg", "tablets", 250, 100,
            Criticality.MEDIUM, 0.9, 0, 20,
            new long[][]{{900, 320}}),

        new Spec("OND", "Ondansetron 4mg", "Ondansetron", 4,
            "Tablet", "4mg", "tablets", 150, 60,
            Criticality.HIGH, 3.4, 1, 17,
            new long[][]{{70, 100}}),

        new Spec("FUR", "Furosemide 40mg", "Furosemide", 3,
            "Tablet", "40mg", "tablets", 200, 80,
            Criticality.HIGH, 0.6, 0, 24,
            new long[][]{{500, 280}}),

        new Spec("HEP", "Heparin 5000IU Injection", "Heparin", 3,
            "Injection", "5000IU", "vials", 120, 50,
            Criticality.CRITICAL, 120, 3, 16,
            new long[][]{{110, 40}}),

        new Spec("DEX", "Dexamethasone 4mg Injection", "Dexamethasone", 8,
            "Injection", "4mg", "ampoules", 150, 60,
            Criticality.HIGH, 9, 1, 14,
            new long[][]{{600, 200}}),

        new Spec("VTC", "Vitamin C 500mg", "Ascorbic acid", 9,
            "Tablet", "500mg", "tablets", 300, 100,
            Criticality.LOW, 0.4, 2, 10,
            new long[][]{{800, 25}}),

        new Spec("ASP", "Aspirin 75mg", "Aspirin", 3,
            "Tablet", "75mg", "tablets", 400, 150,
            Criticality.MEDIUM, 0.3, 0, 32,
            new long[][]{{2000, 300}})
    );

    @Override
    public void run(ApplicationArguments args) {

        if (!props.seed().enabled()) {
            LOG.info("Demo seeding is disabled.");
            return;
        }

        // This standalone seeder never performs destructive resets.
        if (props.seed().reset()) {
            LOG.warn("SEED_RESET=true was detected, but destructive reset is disabled.");
            return;
        }

        // Avoid inserting duplicate or partially overlapping demo data.
        if (hasExistingData()) {
            LOG.info("Existing SmartMed data detected. Seeder skipped; no records changed.");
            return;
        }

        seed();
    }

    private boolean hasExistingData() {
        return mongo.getCollection("medicine_types").countDocuments() > 0
            || mongo.getCollection("suppliers").countDocuments() > 0
            || mongo.getCollection("medicines").countDocuments() > 0
            || mongo.getCollection("users").countDocuments() > 0
            || mongo.getCollection("stock_batches").countDocuments() > 0
            || mongo.getCollection("consumption_log").countDocuments() > 0
            || mongo.getCollection("consumption_allocations").countDocuments() > 0;
    }

    private List<User> createUsers() {

        List<User> users = new ArrayList<>();

        for (String[] data : USERS) {
            User user = new User();

            user.username = data[0];
            user.email = data[0] + "@smartmed.local";
            user.passwordHash = encoder.encode(data[1]);
            user.role = Role.valueOf(data[2]);
            user.fullName = data[3];
            user.department = data[4];
            user.demo = true;
            user.createdAt = Instant.now(clock);

            users.add(mongo.insert(user));
        }

        return users;
    }

    private List<MedicineType> createTypes() {

        List<MedicineType> types = new ArrayList<>();

        for (String name : TYPES) {
            MedicineType type = new MedicineType();

            type.name = name;
            type.description = "DEMO category";
            type.createdAt = Instant.now(clock);

            types.add(mongo.insert(type));
        }

        return types;
    }

    private List<Supplier> createSuppliers() {

        List<Supplier> suppliers = new ArrayList<>();

        for (String[] data : SUPPLIERS) {
            Supplier supplier = new Supplier();

            supplier.name = data[0];
            supplier.contactPerson = data[1];
            supplier.email = data[2];
            supplier.phone = data[3];
            supplier.address = data[4];
            supplier.leadTimeDays = Integer.parseInt(data[5]);
            supplier.demo = true;
            supplier.createdAt = Instant.now(clock);

            suppliers.add(mongo.insert(supplier));
        }

        return suppliers;
    }

    private void seed() {

        long start = System.currentTimeMillis();

        Random random = new Random(20260611L);

        LocalDate today = LocalDate.now(clock);
        Instant now = Instant.now(clock);

        int historyDays = Math.max(1, props.seed().historyDays());

        List<String> departments = props.departments();

        if (departments == null || departments.isEmpty()) {
            departments = List.of(
                "Outpatient",
                "Emergency",
                "ICU",
                "General Ward",
                "Pediatrics",
                "Surgery",
                "Pharmacy"
            );
        }

        LOG.info("Starting SmartMed standalone database demo seeding.");

        List<User> users = createUsers();
        User staff = users.get(0);

        List<MedicineType> types = createTypes();
        List<Supplier> suppliers = createSuppliers();

        List<ConsumptionLog> logs = new ArrayList<>();
        List<ConsumptionAllocation> allocations = new ArrayList<>();

        int eventNumber = 0;

        for (Spec spec : SPECS) {

            Medicine medicine = new Medicine();

            medicine.code = spec.code();
            medicine.name = spec.name();
            medicine.genericName = spec.generic();

            medicine.typeId = types.get(spec.type()).id;

            medicine.form = spec.form();
            medicine.strength = spec.strength();
            medicine.unit = spec.unit();

            medicine.reorderLevel = spec.reorder();
            medicine.criticalLevel = spec.critical();
            medicine.criticality = spec.crit();

            medicine.unitCost = spec.cost();

            medicine.preferredSupplierId =
                suppliers.get(spec.supplier()).id;

            medicine.avgDailyConsumption = spec.rate();

            medicine.active = true;
            medicine.demo = true;

            medicine.createdAt = now;
            medicine.updatedAt = now;
            medicine.createdBy = "seed";

            List<StockBatch> batches = new ArrayList<>();

            long totalQuantity = 0;
            int batchNumber = 1;

            for (long[] batchData : spec.batches()) {

                StockBatch batch = new StockBatch();

                batch.medicineId = null;
                batch.batchNumber = spec.code() + "-"
                    + today.getYear() + "-"
                    + String.format("%02d", batchNumber++);

                batch.supplierId = suppliers.get(spec.supplier()).id;

                batch.quantity = batchData[0];
                batch.initialQuantity = batchData[0];

                batch.expiryDate = today.plusDays(batchData[1]);
                batch.receivedDate = today.minusDays(historyDays + 5L);

                batch.demo = true;
                batch.createdAt = now;
                batch.updatedAt = now;

                batches.add(batch);

                totalQuantity += batchData[0];
            }

            medicine.totalQuantity = totalQuantity;

            Medicine savedMedicine = mongo.insert(medicine);

            // Assign the saved medicine ID to its batches.
            for (StockBatch batch : batches) {
                batch.medicineId = savedMedicine.id;
            }

            // Only unexpired batches are used for historical consumption.
            List<StockBatch> usableBatches = batches.stream()
                .filter(batch -> !batch.expiryDate.isBefore(today))
                .toList();

            List<StockBatch> allocationBatches = new ArrayList<>();

            if (!usableBatches.isEmpty()) {

                for (int day = historyDays; day >= 1; day--) {

                    int eventsPerDay = 1 + random.nextInt(3);

                    for (int event = 0; event < eventsPerDay; event++) {

                        long quantity = Math.max(
                            1,
                            Math.round(
                                spec.rate() / eventsPerDay
                                * (0.6 + random.nextDouble() * 0.8)
                            )
                        );

                        StockBatch selectedBatch =
                            usableBatches.get(
                                random.nextInt(usableBatches.size())
                            );

                        // Historical consumption is accounted for in
                        // initialQuantity, while quantity remains current stock.
                        selectedBatch.initialQuantity += quantity;

                        ConsumptionLog log = new ConsumptionLog();

                        log.eventId = "seed-" + (++eventNumber);
                        log.medicineId = savedMedicine.id;
                        log.medicineName = savedMedicine.name;

                        log.quantity = quantity;

                        log.department = departments.get(
                            random.nextInt(departments.size())
                        );

                        log.userId = staff.id;
                        log.username = staff.username;

                        log.consumedAt = now
                            .minus(day, ChronoUnit.DAYS)
                            .minus(random.nextInt(600), ChronoUnit.MINUTES);

                        log.recordedAt = log.consumedAt;

                        log.allocationCount = 1;
                        log.demo = true;

                        logs.add(log);

                        ConsumptionAllocation allocation =
                            new ConsumptionAllocation();

                        allocation.eventId = log.eventId;
                        allocation.medicineId = savedMedicine.id;
                        allocation.batchNumber = selectedBatch.batchNumber;
                        allocation.quantity = quantity;
                        allocation.expiryDate = selectedBatch.expiryDate;
                        allocation.demo = true;

                        allocations.add(allocation);
                        allocationBatches.add(selectedBatch);
                    }
                }
            }

            // Insert batches first so their MongoDB IDs are populated.
            for (StockBatch batch : batches) {
                mongo.insert(batch);
            }

            // Persist updated historical initial quantities.
            for (StockBatch batch : batches) {
                mongo.save(batch);
            }

            // Link each allocation to the actual inserted batch.
            int startIndex = allocations.size() - allocationBatches.size();

            for (int i = 0; i < allocationBatches.size(); i++) {
                allocations.get(startIndex + i).batchId =
                    allocationBatches.get(i).id;
            }
        }

        if (!logs.isEmpty()) {
            mongo.insert(logs, ConsumptionLog.class);
        }

        if (!allocations.isEmpty()) {
            mongo.insert(allocations, ConsumptionAllocation.class);
        }

        LOG.info(
            "SmartMed demo seeding completed in {} ms.",
            System.currentTimeMillis() - start
        );

        LOG.info(
            "Created {} users, {} categories, {} suppliers, {} medicines, {} batches, {} consumption logs and {} allocations.",
            users.size(),
            types.size(),
            suppliers.size(),
            SPECS.size(),
            SPECS.stream().mapToInt(s -> s.batches().length).sum(),
            logs.size(),
            allocations.size()
        );
    }
}
