package com.smartmed.engine.web.controller;

import com.smartmed.reports.ReportService;
import com.smartmed.security.Roles;
import java.time.Instant;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Reports with JSON, CSV or PDF output ({@code format=json|csv|pdf}). */
@RestController
@RequestMapping("/api/v1/reports")
public class ReportController {

    private final ReportService reports;

    public ReportController(ReportService reports) {
        this.reports = reports;
    }

    /** Medicine-wise and department-wise consumption (Pharmacy Manager). */
    @GetMapping("/consumption")
    @PreAuthorize(Roles.PHARMACY_MGR)
    public ResponseEntity<?> consumption(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                         @RequestParam(defaultValue = "json") String format) {
        ReportService.ConsumptionReport r = reports.consumption(from, to);
        return switch (format.toLowerCase()) {
            case "csv" -> file(reports.consumptionCsv(r), "consumption-report.csv", "text/csv");
            case "pdf" -> file(reports.consumptionPdf(r), "consumption-report.pdf", MediaType.APPLICATION_PDF_VALUE);
            default -> ResponseEntity.ok(r);
        };
    }

    /** Current stock position per medicine (both managers). */
    @GetMapping("/stock")
    @PreAuthorize(Roles.MANAGERS)
    public ResponseEntity<?> stock(@RequestParam(defaultValue = "json") String format) {
        ReportService.StockReport r = reports.stock();
        return switch (format.toLowerCase()) {
            case "csv" -> file(reports.stockCsv(r), "stock-report.csv", "text/csv");
            case "pdf" -> file(reports.stockPdf(r), "stock-report.pdf", MediaType.APPLICATION_PDF_VALUE);
            default -> ResponseEntity.ok(r);
        };
    }

    private static ResponseEntity<byte[]> file(byte[] data, String name, String type) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
                .contentType(MediaType.parseMediaType(type)).body(data);
    }
}
