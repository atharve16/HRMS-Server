package com.hrms.reports;

import com.hrms.attendance.model.AttendanceRecord;
import com.hrms.attendance.repository.AttendanceRepository;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;

@Service
public class AttendanceExcelService {
    private static final String[] STATUS_HEADERS = {
            "Employee ID", "Employee Name", "Date", "Attendance Status"
    };
    private static final String[] HOURS_HEADERS = {
            "Employee ID", "Employee Name", "Date", "Total Working Hours", "Break Hours",
            "Late Minutes", "Early Departure Minutes", "Overtime Minutes"
    };

    private final AttendanceRepository attendance;

    public AttendanceExcelService(AttendanceRepository attendance) {
        this.attendance = attendance;
    }

    public byte[] generate(YearMonth month) {
        List<AttendanceRecord> records = attendance.findAllForWorkDateRangeInclusive(month.atDay(1), month.atEndOfMonth())
                .stream()
                .sorted(Comparator.comparing(AttendanceRecord::getWorkDate,
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(AttendanceRecord::getEmployeeCodeSnapshot,
                                Comparator.nullsLast(String::compareTo)))
                .toList();

        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            Sheet status = workbook.createSheet("Attendance Status");
            Sheet hours = workbook.createSheet("Working Hours");
            writeHeader(status, STATUS_HEADERS);
            writeHeader(hours, HOURS_HEADERS);

            for (AttendanceRecord record : records) {
                String employeeId = record.getEmployeeCodeSnapshot() == null
                        || record.getEmployeeCodeSnapshot().isBlank()
                        ? safe(record.getEmployeeId()) : record.getEmployeeCodeSnapshot();
                String employeeName = safe(record.getEmployeeNameSnapshot());
                String date = record.getWorkDate() == null ? "" : record.getWorkDate().toString();

                writeRow(status.createRow(status.getLastRowNum() + 1), employeeId, employeeName, date,
                        record.getAttendanceStatus() == null ? "" : record.getAttendanceStatus().name());
                writeRow(hours.createRow(hours.getLastRowNum() + 1), employeeId, employeeName, date,
                        hours(record.getTotalWorkedMinutes()), hours(record.getTotalBreakMinutes()),
                        hours(record.getLateByMinutes()), hours(record.getEarlyDepartureByMinutes()),
                        hours(record.getOvertimeMinutes()));
            }

            workbook.write(output);
            return output.toByteArray();
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not generate the attendance Excel workbook", exception);
        }
    }

    private static void writeHeader(Sheet sheet, String[] headers) {
        writeRow(sheet.createRow(0), headers);
    }

    private static void writeRow(Row row, String... values) {
        for (int column = 0; column < values.length; column++) {
            row.createCell(column).setCellValue(values[column]);
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String hours(long minutes) {
        String sign = minutes < 0 ? "-" : "";
        long absolute = minutes < 0 ? -(minutes + 1) + 1 : minutes;
        return "%s%02d:%02d".formatted(sign, absolute / 60, absolute % 60);
    }
}
