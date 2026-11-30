package com.hrms.reports;

import com.hrms.attendance.dto.AttendanceMonthlyReportResponse;
import com.hrms.attendance.model.AttendanceRecord;
import com.hrms.attendance.model.AttendanceSession;
import com.hrms.attendance.repository.AttendanceRepository;
import com.hrms.attendance.service.AttendanceReportService;
import com.hrms.employee.model.Employee;
import com.hrms.employee.repository.EmployeeRepository;
import com.hrms.leave.model.LeaveRequest;
import com.hrms.leave.model.LeaveStatus;
import com.hrms.leave.repository.LeaveRequestRepository;
import com.hrms.payroll.model.PayrollAdjustment;
import com.hrms.payroll.model.PayrollAdjustmentType;
import com.hrms.payroll.model.PayrollRecord;
import com.hrms.payroll.repository.PayrollRecordRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class MonthlyCsvReportService {
    public enum Type { attendance, leave, payroll, employee_summary, complete_monthly_report }
    private static final ZoneId KOLKATA = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private final AttendanceRepository attendance;
    private final LeaveRequestRepository leaves;
    private final PayrollRecordRepository payroll;
    private final EmployeeRepository employees;
    private final AttendanceReportService attendanceReports;

    public MonthlyCsvReportService(AttendanceRepository attendance, LeaveRequestRepository leaves,
            PayrollRecordRepository payroll, EmployeeRepository employees, AttendanceReportService attendanceReports) {
        this.attendance = attendance;
        this.leaves = leaves;
        this.payroll = payroll;
        this.employees = employees;
        this.attendanceReports = attendanceReports;
    }

    public byte[] generate(Type type, YearMonth month) {
        LocalDate from = month.atDay(1), to = month.atEndOfMonth();
        boolean summary = type == Type.employee_summary || type == Type.complete_monthly_report;
        List<AttendanceRecord> attendanceRows = type == Type.attendance || summary
                ? attendance.findByWorkDateBetween(from, to) : List.of();
        List<LeaveRequest> leaveRows = type == Type.leave || summary
                ? leaves.findOverlappingPeriod(from, to) : List.of();
        List<PayrollRecord> payrollRows = type == Type.payroll || summary
                ? payroll.findByPayrollMonthAndPayrollYear(month.getMonthValue(), month.getYear()) : List.of();
        Map<String, Employee> people = employees.findAll().stream().filter(e -> e.getId() != null)
                .collect(Collectors.toMap(Employee::getId, e -> e, (first, ignored) -> first));
        Map<String, AttendanceMonthlyReportResponse.EmployeeRow> summaries = summary ?
                attendanceReports.monthly(month.toString(), null, null).employees().stream()
                        .collect(Collectors.toMap(AttendanceMonthlyReportResponse.EmployeeRow::employeeId, r -> r)) : Map.of();

        StringBuilder csv = new StringBuilder("\uFEFF");
        switch (type) {
            case attendance -> attendance(csv, attendanceRows, people);
            case leave -> leaves(csv, leaveRows, people, from, to);
            case payroll -> payroll(csv, payrollRows, people);
            case employee_summary -> summaries(csv, summaries, attendanceRows, leaveRows, payrollRows, people, from, to, false);
            case complete_monthly_report -> summaries(csv, summaries, attendanceRows, leaveRows, payrollRows, people, from, to, true);
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    private void attendance(StringBuilder csv, List<AttendanceRecord> records, Map<String, Employee> people) {
        row(csv, "Employee ID", "Employee Name", "Date", "Attendance Status", "Check-in Time", "Check-out Time",
                "Working Hours", "Late Arrival (Minutes)", "Overtime Hours", "Remarks");
        records.stream().sorted(Comparator.comparing(AttendanceRecord::getWorkDate, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(AttendanceRecord::getEmployeeId, Comparator.nullsLast(String::compareTo))).forEach(r -> {
            Instant first = r.getSessions().stream().filter(Objects::nonNull).map(AttendanceSession::getCheckInAt).filter(Objects::nonNull).min(Instant::compareTo).orElse(null);
            Instant last = r.getSessions().stream().filter(Objects::nonNull).map(AttendanceSession::getCheckOutAt).filter(Objects::nonNull).max(Instant::compareTo).orElse(null);
            row(csv, code(r.getEmployeeId(), r.getEmployeeCodeSnapshot(), people), name(r.getEmployeeId(), r.getEmployeeNameSnapshot(), people),
                    r.getWorkDate(), r.getAttendanceStatus(), localTime(first), localTime(last), hours(r.getTotalWorkedMinutes()),
                    r.getLateByMinutes(), hours(r.getOvertimeMinutes()), r.getRemarks());
        });
    }

    private void leaves(StringBuilder csv, List<LeaveRequest> records, Map<String, Employee> people, LocalDate from, LocalDate to) {
        row(csv, "Employee ID", "Employee Name", "Leave Type", "Start Date", "End Date", "Leave Days In Month",
                "Leave Status", "Applied Date", "Reviewed By", "Reviewed At", "Admin Remarks");
        records.stream().sorted(Comparator.comparing(LeaveRequest::getStartDate, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(LeaveRequest::getEmployeeId, Comparator.nullsLast(String::compareTo))).forEach(r ->
                row(csv, code(r.getEmployeeId(), r.getEmployeeCodeSnapshot(), people), name(r.getEmployeeId(), null, people),
                        r.getLeaveType(), r.getStartDate(), r.getEndDate(), leaveDays(r, from, to), r.getStatus(),
                        localTime(r.getCreatedAt()), r.getReviewedBy(), localTime(r.getReviewedAt()), r.getAdminRemarks()));
    }

    private void payroll(StringBuilder csv, List<PayrollRecord> records, Map<String, Employee> people) {
        row(csv, "Employee ID", "Employee Name", "Monthly Fixed Salary", "Other Earnings", "Bonuses", "Salary Deduction",
                "Total Deductions", "Net Salary", "Payroll Status");
        records.stream().sorted(Comparator.comparing(PayrollRecord::getEmployeeId, Comparator.nullsLast(String::compareTo))).forEach(r ->
                row(csv, code(r.getEmployeeId(), r.getEmployeeCodeSnapshot(), people), name(r.getEmployeeId(), r.getEmployeeNameSnapshot(), people),
                        r.getMonthlyFixedSalarySnapshot(), sumEarnings(r, false), sumEarnings(r, true), r.getSalaryDeduction(),
                        r.getTotalDeductions(), r.getNetSalary(), r.getStatus()));
    }

    private void summaries(StringBuilder csv, Map<String, AttendanceMonthlyReportResponse.EmployeeRow> summaries,
            List<AttendanceRecord> attendanceRows, List<LeaveRequest> leaveRows, List<PayrollRecord> payrollRows,
            Map<String, Employee> people, LocalDate from, LocalDate to, boolean combined) {
        if (combined) row(csv, "Employee ID", "Employee Name", "Total Working Days", "Present Days", "Absent Days", "Leave Days",
                "Late Arrivals", "Working Hours", "Overtime Hours", "Attendance Records", "Leave Requests", "Approved Leave Days",
                "Monthly Fixed Salary", "Other Earnings", "Bonuses", "Salary Deduction", "Total Deductions", "Net Salary", "Payroll Status");
        else row(csv, "Employee ID", "Employee Name", "Total Working Days", "Present Days", "Absent Days", "Leave Days",
                "Late Arrivals", "Working Hours", "Overtime Hours");

        Map<String, List<AttendanceRecord>> attendanceByPerson = attendanceRows.stream().collect(Collectors.groupingBy(r -> employeeKey(r.getEmployeeId(), r.getEmployeeCodeSnapshot())));
        Map<String, List<LeaveRequest>> leavesByPerson = leaveRows.stream().collect(Collectors.groupingBy(r -> employeeKey(r.getEmployeeId(), r.getEmployeeCodeSnapshot())));
        Map<String, PayrollRecord> payrollByPerson = payrollRows.stream().collect(Collectors.toMap(r -> employeeKey(r.getEmployeeId(), r.getEmployeeCodeSnapshot()), r -> r, (a, b) -> a));
        Set<String> ids = new TreeSet<>();
        ids.addAll(summaries.keySet()); ids.addAll(attendanceByPerson.keySet()); ids.addAll(leavesByPerson.keySet()); ids.addAll(payrollByPerson.keySet());
        for (String id : ids) {
            AttendanceMonthlyReportResponse.EmployeeRow summary = summaries.get(id);
            List<AttendanceRecord> records = attendanceByPerson.getOrDefault(id, List.of());
            List<LeaveRequest> requests = leavesByPerson.getOrDefault(id, List.of());
            PayrollRecord pay = payrollByPerson.get(id);
            BigDecimal approvedDays = requests.stream().filter(r -> r.getStatus() == LeaveStatus.APPROVED)
                    .map(r -> leaveDays(r, from, to)).reduce(BigDecimal.ZERO, BigDecimal::add).stripTrailingZeros();
            long present = summary == null ? records.stream().filter(r -> r.getAttendanceStatus() != null &&
                    Set.of("PRESENT", "PARTIAL", "HALF_DAY").contains(r.getAttendanceStatus().name())).count()
                    : summary.presentDays() + summary.halfDays();
            long absent = summary == null ? records.stream().filter(r -> r.getAttendanceStatus() != null && r.getAttendanceStatus().name().equals("ABSENT")).count() : summary.absentDays();
            BigDecimal leave = approvedDays;
            long working = summary == null ? present + absent : summary.days().values().stream()
                    .filter(d -> Set.of("PRESENT", "HALF_DAY", "ABSENT", "LEAVE", "IN_PROGRESS", "UPCOMING").contains(d.status())).count();
            long late = records.stream().filter(r -> r.getLateByMinutes() > 0).count();
            long worked = summary == null ? records.stream().mapToLong(AttendanceRecord::getTotalWorkedMinutes).sum() : summary.totalWorkedMinutes();
            long overtime = summary == null ? records.stream().mapToLong(AttendanceRecord::getOvertimeMinutes).sum() : summary.totalOvertimeMinutes();
            String snapshotCode = pay != null ? pay.getEmployeeCodeSnapshot() : records.isEmpty() ? requests.isEmpty() ? null : requests.getFirst().getEmployeeCodeSnapshot() : records.getFirst().getEmployeeCodeSnapshot();
            String snapshotName = pay != null ? pay.getEmployeeNameSnapshot() : records.isEmpty() ? null : records.getFirst().getEmployeeNameSnapshot();
            if (snapshotCode == null || snapshotCode.isBlank()) snapshotCode = summary == null ? null : summary.employeeCode();
            if (snapshotName == null || snapshotName.isBlank()) snapshotName = summary == null ? null : summary.employeeName();
            List<Object> values = new ArrayList<>(List.of(code(id, snapshotCode, people), name(id, snapshotName, people), working, present, absent, leave, late, hours(worked), hours(overtime)));
            if (combined) {
                values.add(records.size()); values.add(requests.size()); values.add(approvedDays);
                values.add(pay == null ? null : pay.getMonthlyFixedSalarySnapshot());
                values.add(pay == null ? null : sumEarnings(pay, false)); values.add(pay == null ? null : sumEarnings(pay, true));
                values.add(pay == null ? null : pay.getSalaryDeduction()); values.add(pay == null ? null : pay.getTotalDeductions());
                values.add(pay == null ? null : pay.getNetSalary()); values.add(pay == null ? null : pay.getStatus());
            }
            row(csv, values.toArray());
        }
    }

    private Set<LocalDate> leaveDates(LeaveRequest request, LocalDate from, LocalDate to) {
        if (request.getLeaveDates() != null && !request.getLeaveDates().isEmpty()) return request.getLeaveDates().stream()
                .filter(Objects::nonNull)
                .filter(d -> !d.isBefore(from) && !d.isAfter(to)).collect(Collectors.toSet());
        if (request.getStartDate() == null || request.getEndDate() == null) return Set.of();
        LocalDate first = request.getStartDate().isBefore(from) ? from : request.getStartDate();
        LocalDate last = request.getEndDate().isAfter(to) ? to : request.getEndDate();
        return first.isAfter(last) ? Set.of() : first.datesUntil(last.plusDays(1)).collect(Collectors.toSet());
    }

    private BigDecimal leaveDays(LeaveRequest request, LocalDate from, LocalDate to) {
        Set<LocalDate> monthlyDates = leaveDates(request, from, to);
        if (monthlyDates.isEmpty()) return BigDecimal.ZERO;
        if (request.getTotalDays() == null) return BigDecimal.valueOf(monthlyDates.size());
        if (request.getStartDate() != null && request.getEndDate() != null &&
                !request.getStartDate().isBefore(from) && !request.getEndDate().isAfter(to)) return request.getTotalDays();
        int allDates = request.getLeaveDates() != null && !request.getLeaveDates().isEmpty()
                ? new HashSet<>(request.getLeaveDates()).size()
                : (int) (request.getStartDate().datesUntil(request.getEndDate().plusDays(1)).count());
        return allDates == 0 ? BigDecimal.ZERO : request.getTotalDays()
                .multiply(BigDecimal.valueOf(monthlyDates.size()))
                .divide(BigDecimal.valueOf(allDates), 2, java.math.RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private BigDecimal sumEarnings(PayrollRecord record, boolean bonuses) {
        return (record.getEarnings() == null ? List.<PayrollAdjustment>of() : record.getEarnings()).stream()
                .filter(Objects::nonNull).filter(a -> a.getAmount() != null)
                .filter(a -> (a.getType() == PayrollAdjustmentType.BONUS) == bonuses)
                .map(PayrollAdjustment::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private String code(String id, String snapshot, Map<String, Employee> people) {
        Employee e = people.get(id);
        return snapshot != null && !snapshot.isBlank() ? snapshot : e != null && e.getEmployeeCode() != null ? e.getEmployeeCode() : id;
    }
    private String employeeKey(String id, String snapshotCode) {
        return id != null && !id.isBlank() ? id : snapshotCode != null ? snapshotCode : "";
    }
    private String name(String id, String snapshot, Map<String, Employee> people) {
        Employee e = people.get(id);
        String current = e == null ? "" : ((e.getFirstName() == null ? "" : e.getFirstName()) + " " + (e.getLastName() == null ? "" : e.getLastName())).trim();
        return snapshot != null && !snapshot.isBlank() ? snapshot : current;
    }
    private String localTime(Instant instant) { return instant == null ? "" : TIME.format(instant.atZone(KOLKATA)); }
    private String hours(long minutes) { return BigDecimal.valueOf(minutes).divide(BigDecimal.valueOf(60), 2, java.math.RoundingMode.HALF_UP).toPlainString(); }
    static void row(StringBuilder csv, Object... values) {
        for (int i = 0; i < values.length; i++) {
            if (i > 0) csv.append(',');
            String value = values[i] == null ? "" : values[i].toString();
            // Quoting every field also prevents spreadsheet formula execution from user entered text.
            if (!value.isEmpty() && "=+-@\t\r".indexOf(value.charAt(0)) >= 0) value = "'" + value;
            csv.append('"').append(value.replace("\"", "\"\"")).append('"');
        }
        csv.append("\r\n");
    }
}
