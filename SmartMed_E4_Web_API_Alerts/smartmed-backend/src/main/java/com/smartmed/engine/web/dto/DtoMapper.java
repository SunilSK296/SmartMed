package com.smartmed.engine.web.dto;

import com.smartmed.batch.StockBatch;
import com.smartmed.engine.database.repository.MedicineRepository;
import com.smartmed.engine.database.repository.MedicineTypeRepository;
import com.smartmed.engine.database.repository.SupplierRepository;
import com.smartmed.medicine.Medicine;
import com.smartmed.medicine.MedicineType;
import com.smartmed.supplier.Supplier;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Maps documents to DTOs with bulk name look-ups (one query per kind, never one per row). */
@Component
public class DtoMapper {

    private final MedicineTypeRepository types;
    private final MedicineRepository medicines;
    private final SupplierRepository suppliers;
    private final Clock clock;

    public DtoMapper(MedicineTypeRepository types, MedicineRepository medicines, SupplierRepository suppliers, Clock clock) {
        this.types = types;
        this.medicines = medicines;
        this.suppliers = suppliers;
        this.clock = clock;
    }

    public Dtos.MedicineDto medicine(Medicine m) {
        return medicines(List.of(m)).get(0);
    }

    public List<Dtos.MedicineDto> medicines(Collection<Medicine> list) {
        Map<String, String> typeNames = new HashMap<>();
        Collection<String> ids = list.stream().map(m -> m.typeId).filter(t -> t != null).distinct().toList();
        if (!ids.isEmpty()) {
            types.findAllById(ids).forEach((MedicineType t) -> typeNames.put(t.id, t.name));
        }
        return list.stream().map(m -> Dtos.MedicineDto.from(m, m.typeId == null ? null : typeNames.get(m.typeId))).toList();
    }

    public Dtos.BatchDto batch(StockBatch b) {
        return batches(List.of(b)).get(0);
    }

    public List<Dtos.BatchDto> batches(Collection<StockBatch> list) {
        Map<String, String> med = medicineNames(list.stream().map(b -> b.medicineId).toList());
        Map<String, String> sup = supplierNames(list.stream().map(b -> b.supplierId).filter(s -> s != null).toList());
        LocalDate today = LocalDate.now(clock);
        return list.stream().map(b -> Dtos.BatchDto.from(b, med.get(b.medicineId), b.supplierId == null ? null
                : sup.get(b.supplierId), today)).toList();
    }

    public Map<String, String> medicineNames(Collection<String> ids) {
        return medicines.findAllById(ids.stream().distinct().toList()).stream()
                .collect(Collectors.toMap(m -> m.id, m -> m.name));
    }

    public Map<String, String> supplierNames(Collection<String> ids) {
        return suppliers.findAllById(ids.stream().distinct().toList()).stream()
                .collect(Collectors.toMap((Supplier s) -> s.id, s -> s.name));
    }
}
