package com.hrms.reports;

import com.hrms.common.exceptions.ApiException;
import com.hrms.common.exceptions.ErrorCode;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.DateTimeException;
import java.time.Month;
import java.time.YearMonth;
import java.util.Locale;

@RestController
@RequestMapping("/api/v1/admin/reports")
@SecurityRequirement(name = "bearerAuth")
@PreAuthorize("hasRole('ADMIN')")
public class AdminMonthlyReportController {
    private final MonthlyCsvReportService reports;

    public AdminMonthlyReportController(MonthlyCsvReportService reports) { this.reports = reports; }

    @GetMapping(value = "/{type}", produces = "text/csv")
    public ResponseEntity<byte[]> download(@PathVariable MonthlyCsvReportService.Type type,
            @RequestParam int month, @RequestParam int year) {
        YearMonth selected;
        try {
            selected = YearMonth.of(year, month);
        } catch (DateTimeException exception) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, HttpStatus.BAD_REQUEST, "Invalid month or year");
        }
        String filename = type.name() + "_" + Month.of(month).getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)
                + "_" + year + ".csv";
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(reports.generate(type, selected));
    }
}
