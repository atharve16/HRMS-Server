package com.hrms.reports;

import com.hrms.attendance.model.AttendanceRecord;
import com.hrms.attendance.model.AttendanceStatus;
import com.hrms.attendance.repository.AttendanceRepository;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AttendanceExcelServiceTest {
    private final AttendanceRepository attendance = mock(AttendanceRepository.class);
    private final AttendanceExcelService service = new AttendanceExcelService(attendance);

    @Test
    void novemberWorkbookUsesSnapshotsAndStoredMinutesInExactlyTwoSheets() throws Exception {
        AttendanceRecord record = new AttendanceRecord();
        record.setEmployeeCodeSnapshot("EMP,001");
        record.setEmployeeNameSnapshot("Anita \"A\" Rao");
        record.setWorkDate(LocalDate.of(2026, 11, 30));
        record.setAttendanceStatus(AttendanceStatus.PRESENT);
        record.setTotalWorkedMinutes(1530);
        record.setTotalBreakMinutes(45);
        record.setLateByMinutes(7);
        record.setEarlyDepartureByMinutes(0);
        record.setOvertimeMinutes(90);
        when(attendance.findAllForWorkDateRangeInclusive(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
                .thenReturn(List.of(record));

        try (XSSFWorkbook workbook = open(service.generate(YearMonth.of(2026, 11)))) {
            assertEquals(2, workbook.getNumberOfSheets());
            assertEquals("Attendance Status", workbook.getSheetAt(0).getSheetName());
            assertEquals("Working Hours", workbook.getSheetAt(1).getSheetName());
            assertRow(workbook, 0, 0, "Employee ID", "Employee Name", "Date", "Attendance Status");
            assertRow(workbook, 1, 0, "Employee ID", "Employee Name", "Date", "Total Working Hours",
                    "Break Hours", "Late Minutes", "Early Departure Minutes", "Overtime Minutes");
            assertRow(workbook, 0, 1, "EMP,001", "Anita \"A\" Rao", "2026-11-30", "PRESENT");
            assertRow(workbook, 1, 1, "EMP,001", "Anita \"A\" Rao", "2026-11-30",
                    "25:30", "00:45", "00:07", "00:00", "01:30");
            assertEquals(1, workbook.getSheetAt(0).getLastRowNum());
            assertEquals(1, workbook.getSheetAt(1).getLastRowNum());
        }
        verify(attendance, times(1)).findAllForWorkDateRangeInclusive(
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30));
    }

    @Test
    void emptyMonthStillProducesTwoHeaderOnlySheets() throws Exception {
        when(attendance.findAllForWorkDateRangeInclusive(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)))
                .thenReturn(List.of());

        try (XSSFWorkbook workbook = open(service.generate(YearMonth.of(2026, 12)))) {
            assertEquals(2, workbook.getNumberOfSheets());
            assertEquals(0, workbook.getSheetAt(0).getLastRowNum());
            assertEquals(0, workbook.getSheetAt(1).getLastRowNum());
            assertEquals("Employee ID", workbook.getSheetAt(0).getRow(0).getCell(0).getStringCellValue());
            assertEquals("Employee ID", workbook.getSheetAt(1).getRow(0).getCell(0).getStringCellValue());
        }
    }

    @Test
    void absentOptionalSnapshotsAndStatusDoNotPreventExport() throws Exception {
        AttendanceRecord record = new AttendanceRecord();
        record.setEmployeeId("stored-employee-id");
        record.setWorkDate(LocalDate.of(2026, 11, 1));
        when(attendance.findAllForWorkDateRangeInclusive(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
                .thenReturn(List.of(record));

        try (XSSFWorkbook workbook = open(service.generate(YearMonth.of(2026, 11)))) {
            assertRow(workbook, 0, 1, "stored-employee-id", "", "2026-11-01", "");
            assertRow(workbook, 1, 1, "stored-employee-id", "", "2026-11-01",
                    "00:00", "00:00", "00:00", "00:00", "00:00");
        }
    }

    private static XSSFWorkbook open(byte[] bytes) throws Exception {
        assertTrue(bytes.length > 4);
        assertEquals('P', bytes[0]);
        assertEquals('K', bytes[1]);
        return new XSSFWorkbook(new ByteArrayInputStream(bytes));
    }

    private static void assertRow(XSSFWorkbook workbook, int sheet, int row, String... expected) {
        assertEquals(expected.length, workbook.getSheetAt(sheet).getRow(row).getLastCellNum());
        for (int column = 0; column < expected.length; column++) {
            assertEquals(expected[column], workbook.getSheetAt(sheet).getRow(row).getCell(column).getStringCellValue());
        }
    }
}
