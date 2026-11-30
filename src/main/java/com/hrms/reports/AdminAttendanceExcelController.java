package com.hrms.reports;

import com.hrms.common.exceptions.ApiException;
import com.hrms.common.exceptions.ErrorCode;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.DateTimeException;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.Locale;

@RestController
@RequestMapping("/api/v1/admin/reports/attendance")
@PreAuthorize("hasRole('ADMIN')")
@SecurityRequirement(name = "bearerAuth")
public class AdminAttendanceExcelController {
    private static final MediaType XLSX = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final AttendanceExcelService excel;

    public AdminAttendanceExcelController(AttendanceExcelService excel) {
        this.excel = excel;
    }

    @GetMapping(value = "/excel", produces = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    public ResponseEntity<byte[]> download(@RequestParam int month, @RequestParam int year) {
        YearMonth selected;
        try {
            selected = YearMonth.of(year, month);
            if (year < 1 || year > 9999) {
                throw new DateTimeException("Year is outside the supported range");
            }
        } catch (DateTimeException exception) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, HttpStatus.BAD_REQUEST, "Invalid month or year");
        }

        String filename = "HRMS_Attendance_"
                + selected.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH)
                + "_" + year + ".xlsx";
        byte[] workbook = excel.generate(selected);
        return ResponseEntity.ok()
                .contentType(XLSX)
                .contentLength(workbook.length)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(workbook);
    }
}
