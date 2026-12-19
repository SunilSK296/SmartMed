package com.smartmed.engine.database.repository;

import com.smartmed.SmartMedApplication;
import com.smartmed.engine.daa.priority.Criticality;
import com.smartmed.medicine.Medicine;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
    classes = SmartMedApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.NONE
)
@Testcontainers
class MedicineRepositoryIT {

    @Container
    static final MongoDBContainer MONGO =
        new MongoDBContainer(DockerImageName.parse("mongo:7.0"));

    @DynamicPropertySource
    static void configureMongo(DynamicPropertyRegistry registry) {
        registry.add("spring.data.mongodb.uri", MONGO::getReplicaSetUrl);
    }

    @Autowired
    private MedicineRepository medicineRepository;

    @BeforeEach
    void cleanTestDatabase() {
        medicineRepository.deleteAll();
    }

    private Medicine createMedicine(String code, String name) {
        Medicine medicine = new Medicine();
        medicine.code = code;
        medicine.name = name;
        medicine.genericName = name;
        medicine.typeId = "TEST-TYPE";
        medicine.form = "Tablet";
        medicine.strength = "500mg";
        medicine.unit = "tablet";
        medicine.reorderLevel = 20;
        medicine.criticalLevel = 5;
        medicine.criticality = Criticality.MEDIUM;
        medicine.unitCost = 10.0;
        medicine.totalQuantity = 100;
        medicine.avgDailyConsumption = 5.0;
        medicine.active = true;
        medicine.demo = false;
        return medicine;
    }

    @Test
    void shouldSaveAndRetrieveMedicine() {
        Medicine saved = medicineRepository.save(
            createMedicine("TEST-001", "Test Medicine")
        );

        assertNotNull(saved.id);

        Medicine retrieved =
            medicineRepository.findById(saved.id).orElseThrow();

        assertEquals("TEST-001", retrieved.code);
        assertEquals("Test Medicine", retrieved.name);
    }

    @Test
    void shouldFindMedicineByCode() {
        medicineRepository.save(
            createMedicine("TEST-002", "Paracetamol Test")
        );

        var result = medicineRepository.findByCode("TEST-002");

        assertTrue(result.isPresent());
        assertEquals("Paracetamol Test", result.get().name);
    }

    @Test
    void shouldCheckMedicineCodeExistence() {
        medicineRepository.save(
            createMedicine("TEST-003", "Existence Test")
        );

        assertTrue(medicineRepository.existsByCode("TEST-003"));
        assertFalse(medicineRepository.existsByCode("UNKNOWN"));
    }

    @Test
    void shouldCheckMedicineTypeExistence() {
        medicineRepository.save(
            createMedicine("TEST-004", "Type Test")
        );

        assertTrue(medicineRepository.existsByTypeId("TEST-TYPE"));
        assertFalse(medicineRepository.existsByTypeId("UNKNOWN-TYPE"));
    }

    @Test
    void shouldFindOnlyActiveMedicines() {
        Medicine active = createMedicine("TEST-005", "Active Test");

        Medicine inactive = createMedicine("TEST-006", "Inactive Test");
        inactive.active = false;

        medicineRepository.save(active);
        medicineRepository.save(inactive);

        List<Medicine> results = medicineRepository.findByActiveTrue();

        assertEquals(1, results.size());
        assertEquals("TEST-005", results.get(0).code);
    }

    @Test
    void shouldUpdateMedicine() {
        Medicine medicine = medicineRepository.save(
            createMedicine("TEST-007", "Original Name")
        );

        medicine.name = "Updated Name";
        medicineRepository.save(medicine);

        Medicine updated =
            medicineRepository.findById(medicine.id).orElseThrow();

        assertEquals("Updated Name", updated.name);
    }

    @Test
    void shouldDeleteMedicine() {
        Medicine medicine = medicineRepository.save(
            createMedicine("TEST-008", "Delete Test")
        );

        medicineRepository.deleteById(medicine.id);

        assertFalse(medicineRepository.existsById(medicine.id));
    }
}