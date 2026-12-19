package com.smartmed.engine.web.controller;

import com.smartmed.common.PageResponse;
import com.smartmed.engine.daa.priority.Criticality;
import com.smartmed.engine.web.dto.DtoMapper;
import com.smartmed.engine.web.dto.Dtos;
import com.smartmed.medicine.Medicine;
import com.smartmed.medicine.MedicineRequest;
import com.smartmed.medicine.MedicineService;
import com.smartmed.medicine.MedicineType;
import com.smartmed.medicine.MedicineTypeRequest;
import com.smartmed.security.Roles;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Medicine master data. Everybody may search/view; only the Pharmacy Manager may change it. */
@RestController
@RequestMapping("/api/v1")
public class MedicineController {

    private final MedicineService service;
    private final DtoMapper mapper;

    public MedicineController(MedicineService service, DtoMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @GetMapping("/medicines")
    @PreAuthorize(Roles.ANY)
    public PageResponse<Dtos.MedicineDto> search(@RequestParam(required = false) String q,
                                                 @RequestParam(required = false) String typeId,
                                                 @RequestParam(required = false) Criticality criticality,
                                                 @RequestParam(required = false) String stockStatus,
                                                 @RequestParam(required = false) Boolean active,
                                                 @PageableDefault(size = 20, sort = "name") Pageable pageable) {
        Page<Medicine> page = service.search(q, typeId, criticality, stockStatus, active, pageable);
        return new PageResponse<>(mapper.medicines(page.getContent()), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }

    @GetMapping("/medicines/{id}")
    @PreAuthorize(Roles.ANY)
    public Dtos.MedicineDto get(@PathVariable String id) {
        return mapper.medicine(service.get(id));
    }

    @PostMapping("/medicines")
    @PreAuthorize(Roles.PHARMACY_MGR)
    public ResponseEntity<Dtos.MedicineDto> create(@Valid @RequestBody MedicineRequest r) {
        return ResponseEntity.status(HttpStatus.CREATED).body(mapper.medicine(service.create(r)));
    }

    @PutMapping("/medicines/{id}")
    @PreAuthorize(Roles.PHARMACY_MGR)
    public Dtos.MedicineDto update(@PathVariable String id, @Valid @RequestBody MedicineRequest r) {
        return mapper.medicine(service.update(id, r));
    }

    /** 204 if the medicine was physically deleted, 200 with a message if it was only deactivated. */
    @DeleteMapping("/medicines/{id}")
    @PreAuthorize(Roles.PHARMACY_MGR)
    public ResponseEntity<?> delete(@PathVariable String id) {
        boolean deleted = service.delete(id);
        return deleted ? ResponseEntity.noContent().build()
                : ResponseEntity.ok(java.util.Map.of("deactivated", true,
                "message", "Medicine has history and was deactivated instead of deleted"));
    }

    // ------------------------------------------------------------------ categories

    @GetMapping("/medicine-types")
    @PreAuthorize(Roles.ANY)
    public List<MedicineType> types() {
        return service.listTypes();
    }

    @PostMapping("/medicine-types")
    @PreAuthorize(Roles.PHARMACY_MGR)
    public ResponseEntity<MedicineType> createType(@Valid @RequestBody MedicineTypeRequest r) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createType(r));
    }

    @PutMapping("/medicine-types/{id}")
    @PreAuthorize(Roles.PHARMACY_MGR)
    public MedicineType updateType(@PathVariable String id, @Valid @RequestBody MedicineTypeRequest r) {
        return service.updateType(id, r);
    }

    @DeleteMapping("/medicine-types/{id}")
    @PreAuthorize(Roles.PHARMACY_MGR)
    public ResponseEntity<Void> deleteType(@PathVariable String id) {
        service.deleteType(id);
        return ResponseEntity.noContent().build();
    }
}
