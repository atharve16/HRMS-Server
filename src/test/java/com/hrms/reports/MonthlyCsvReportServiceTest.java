package com.hrms.reports;

import com.hrms.attendance.dto.AttendanceMonthlyReportResponse;
import com.hrms.attendance.model.*;
import com.hrms.attendance.repository.AttendanceRepository;
import com.hrms.attendance.service.AttendanceReportService;
import com.hrms.employee.repository.EmployeeRepository;
import com.hrms.leave.model.*;
import com.hrms.leave.repository.LeaveRequestRepository;
import com.hrms.payroll.model.*;
import com.hrms.payroll.repository.PayrollRecordRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MonthlyCsvReportServiceTest {
    private final AttendanceRepository attendance = mock(AttendanceRepository.class);
    private final LeaveRequestRepository leaves = mock(LeaveRequestRepository.class);
    private final PayrollRecordRepository payroll = mock(PayrollRecordRepository.class);
    private final EmployeeRepository employees = mock(EmployeeRepository.class);
    private final AttendanceReportService attendanceReports = mock(AttendanceReportService.class);
    private final MonthlyCsvReportService service = new MonthlyCsvReportService(attendance, leaves, payroll, employees, attendanceReports);

    @BeforeEach void empty() {
        when(attendance.findByWorkDateBetween(any(), any())).thenReturn(List.of());
        when(leaves.findOverlappingPeriod(any(), any())).thenReturn(List.of());
        when(payroll.findByPayrollMonthAndPayrollYear(anyInt(), anyInt())).thenReturn(List.of());
        when(employees.findAll()).thenReturn(List.of());
        when(attendanceReports.monthly(anyString(), isNull(), isNull())).thenReturn(
                new AttendanceMonthlyReportResponse("2026-11", List.of(), List.of(), null));
    }

    private String csv(MonthlyCsvReportService.Type type) {
        return new String(service.generate(type, YearMonth.of(2026, 11)), StandardCharsets.UTF_8);
    }

    @Test void filtersUsingExactMonthBoundariesAndProducesHeaderForEmptyData() {
        String result = csv(MonthlyCsvReportService.Type.attendance);
        verify(attendance).findByWorkDateBetween(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30));
        verifyNoInteractions(leaves, payroll, attendanceReports);
        assertTrue(result.startsWith("\uFEFF\"Employee ID\""));
        assertEquals(1, result.lines().count());
    }

    @Test void januaryAndDecemberDoNotCrossYearBoundaries() {
        service.generate(MonthlyCsvReportService.Type.attendance, YearMonth.of(2027, 1));
        verify(attendance).findByWorkDateBetween(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 31));
        service.generate(MonthlyCsvReportService.Type.attendance, YearMonth.of(2026, 12));
        verify(attendance).findByWorkDateBetween(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31));
        verifyNoInteractions(leaves, payroll, attendanceReports);
    }

    @Test void attendanceDownloadDoesNotDependOnLeavePayrollOrSummaryQueries() {
        when(leaves.findOverlappingPeriod(any(), any())).thenThrow(new IllegalStateException("unrelated leave query failed"));
        when(payroll.findByPayrollMonthAndPayrollYear(anyInt(), anyInt())).thenThrow(new IllegalStateException("unrelated payroll query failed"));
        when(attendanceReports.monthly(anyString(), isNull(), isNull())).thenThrow(new IllegalStateException("unrelated summary failed"));
        assertTrue(csv(MonthlyCsvReportService.Type.attendance).startsWith("\uFEFF\"Employee ID\""));
        verifyNoInteractions(leaves, payroll, attendanceReports);
    }

    @Test void optionalAttendanceFieldsCanBeMissing() {
        AttendanceRecord record = new AttendanceRecord();
        record.setEmployeeId("e1");
        record.setWorkDate(LocalDate.of(2026, 11, 1));
        record.setSessions(new ArrayList<>(Arrays.asList(null, new AttendanceSession())));
        when(attendance.findByWorkDateBetween(any(), any())).thenReturn(List.of(record));
        String result = csv(MonthlyCsvReportService.Type.attendance);
        assertTrue(result.contains("\"2026-11-01\",\"\",\"\",\"\""));
    }

    @Test void individualLeaveAndPayrollDownloadsUseTheirOwnMonthQueries() {
        csv(MonthlyCsvReportService.Type.leave);
        verify(leaves).findOverlappingPeriod(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30));
        verifyNoInteractions(attendance, payroll, attendanceReports);
        csv(MonthlyCsvReportService.Type.payroll);
        verify(payroll).findByPayrollMonthAndPayrollYear(11, 2026);
        verifyNoInteractions(attendance, attendanceReports);
    }

    @Test void allReportTypesReturnCsvHeadersWhenCollectionsAreEmpty() {
        for (MonthlyCsvReportService.Type type : MonthlyCsvReportService.Type.values()) {
            String result = csv(type);
            assertTrue(result.startsWith("\uFEFF\"Employee ID\",\"Employee Name\""), type.name());
            assertEquals(1, result.lines().count(), type.name());
        }
    }

    @Test void combinedReportUsesSnapshotCodeWhenLegacyRecordHasNoEmployeeId() {
        AttendanceRecord record = new AttendanceRecord();
        record.setEmployeeCodeSnapshot("EMP-LEGACY");
        record.setEmployeeNameSnapshot("Legacy Name");
        record.setWorkDate(LocalDate.of(2026, 11, 5));
        record.setAttendanceStatus(AttendanceStatus.PRESENT);
        when(attendance.findByWorkDateBetween(any(), any())).thenReturn(List.of(record));
        String result = csv(MonthlyCsvReportService.Type.complete_monthly_report);
        assertTrue(result.contains("\"EMP-LEGACY\",\"Legacy Name\""));
    }

    @Test void escapesQuotedCommasAndLineBreaksAndFormatsKolkataTime() {
        AttendanceRecord record = new AttendanceRecord();
        record.setEmployeeId("e1"); record.setEmployeeCodeSnapshot("E,1"); record.setEmployeeNameSnapshot("A \"Name\"");
        record.setWorkDate(LocalDate.of(2026, 11, 1)); record.setAttendanceStatus(AttendanceStatus.PRESENT);
        record.setRemarks("first, line\nsecond"); record.setTotalWorkedMinutes(480);
        AttendanceSession session = new AttendanceSession();
        session.setCheckInAt(Instant.parse("2026-11-01T03:30:00Z")); record.setSessions(List.of(session));
        when(attendance.findByWorkDateBetween(any(), any())).thenReturn(List.of(record));
        String result = csv(MonthlyCsvReportService.Type.attendance);
        assertTrue(result.contains("\"E,1\""));
        assertTrue(result.contains("\"A \"\"Name\"\"\""));
        assertTrue(result.contains("\"first, line\nsecond\""));
        assertTrue(result.contains("\"2026-11-01 09:00:00\""));
        assertTrue(result.contains("\"8.00\""));
    }

    @Test void countsApprovedLeaveAndUsesCalculatedAttendanceSummary() {
        AttendanceMonthlyReportResponse.EmployeeRow row = new AttendanceMonthlyReportResponse.EmployeeRow(
                "e1", "E1", "Ada", null, Map.of("2026-11-01", new AttendanceMonthlyReportResponse.DayEntry("PRESENT", 480, 60, 5, 480),
                "2026-11-02", new AttendanceMonthlyReportResponse.DayEntry("ABSENT", 0, 0, 0, 480),
                "2026-11-03", new AttendanceMonthlyReportResponse.DayEntry("LEAVE", 0, 0, 0, 480)), 1, 0, 1, 480, 60, 5);
        when(attendanceReports.monthly(anyString(), isNull(), isNull())).thenReturn(new AttendanceMonthlyReportResponse("2026-11", List.of(), List.of(row), null));
        LeaveRequest approved = new LeaveRequest(); approved.setEmployeeId("e1"); approved.setStatus(LeaveStatus.APPROVED);
        approved.setStartDate(LocalDate.of(2026, 10, 31)); approved.setEndDate(LocalDate.of(2026, 11, 3));
        approved.setLeaveDates(List.of(LocalDate.of(2026, 10, 31), LocalDate.of(2026, 11, 3)));
        LeaveRequest rejected = new LeaveRequest(); rejected.setEmployeeId("e1"); rejected.setStatus(LeaveStatus.REJECTED);
        rejected.setStartDate(LocalDate.of(2026, 11, 4)); rejected.setEndDate(LocalDate.of(2026, 11, 4));
        rejected.setLeaveDates(List.of(LocalDate.of(2026, 11, 4)));
        when(leaves.findOverlappingPeriod(any(), any())).thenReturn(List.of(approved, rejected));
        AttendanceRecord record = new AttendanceRecord(); record.setEmployeeId("e1"); record.setLateByMinutes(5);
        when(attendance.findByWorkDateBetween(any(), any())).thenReturn(List.of(record));
        String result = csv(MonthlyCsvReportService.Type.employee_summary);
        assertTrue(result.contains("\"E1\",\"Ada\",\"3\",\"1\",\"1\",\"1\",\"1\",\"8.00\",\"1.00\""));
    }

    @Test void payrollUsesStoredAmountsAndStatus() {
        PayrollRecord record = new PayrollRecord(); record.setEmployeeId("e1"); record.setEmployeeCodeSnapshot("E1");
        record.setMonthlyFixedSalarySnapshot(new BigDecimal("50000.00")); record.setSalaryDeduction(new BigDecimal("1000.00"));
        record.setTotalDeductions(new BigDecimal("1200.00")); record.setNetSalary(new BigDecimal("49800.00"));
        record.setStatus(PayrollStatus.FINALIZED);
        PayrollAdjustment bonus = new PayrollAdjustment(); bonus.setType(PayrollAdjustmentType.BONUS); bonus.setAmount(new BigDecimal("500.00"));
        PayrollAdjustment other = new PayrollAdjustment(); other.setType(PayrollAdjustmentType.OTHER_EARNING); other.setAmount(new BigDecimal("500.00"));
        record.setEarnings(List.of(bonus, other));
        when(payroll.findByPayrollMonthAndPayrollYear(11, 2026)).thenReturn(List.of(record));
        String result = csv(MonthlyCsvReportService.Type.payroll);
        assertTrue(result.contains("\"50000.00\",\"500.00\",\"500.00\",\"1000.00\",\"1200.00\",\"49800.00\",\"FINALIZED\""));
    }

    @Test void preservesFractionalLeaveDaysWithinSelectedMonth() {
        LeaveRequest request = new LeaveRequest(); request.setEmployeeId("e1"); request.setEmployeeCodeSnapshot("E1");
        request.setLeaveType(LeaveType.CL); request.setStatus(LeaveStatus.APPROVED);
        request.setStartDate(LocalDate.of(2026, 11, 10)); request.setEndDate(LocalDate.of(2026, 11, 10));
        request.setLeaveDates(List.of(LocalDate.of(2026, 11, 10))); request.setTotalDays(new BigDecimal("0.5"));
        when(leaves.findOverlappingPeriod(any(), any())).thenReturn(List.of(request));
        assertTrue(csv(MonthlyCsvReportService.Type.leave).contains("\"0.5\""));
        assertTrue(csv(MonthlyCsvReportService.Type.employee_summary).contains("\"0.5\""));
    }

    @Test void controllerRequiresAdminRole() {
        PreAuthorize authorization = AdminMonthlyReportController.class.getAnnotation(PreAuthorize.class);
        assertNotNull(authorization);
        assertEquals("hasRole('ADMIN')", authorization.value());
    }
}
