package com.hrms.attendance.repository;
import com.hrms.attendance.model.AttendanceRecord;import com.hrms.attendance.model.SessionStatus;import java.time.LocalDate;import java.util.*;import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;
public interface AttendanceRepository extends MongoRepository<AttendanceRecord,String>,AttendanceRepositoryCustom {
    Optional<AttendanceRecord> findByEmployeeIdAndWorkDate(String employeeId,LocalDate workDate);
    List<AttendanceRecord> findByEmployeeIdAndWorkDateIn(String employeeId,Collection<LocalDate> dates);
    List<AttendanceRecord> findByEmployeeIdAndWorkDateBetween(String employeeId,LocalDate from,LocalDate to);
    List<AttendanceRecord> findBySessionsStatus(SessionStatus status);
    List<AttendanceRecord> findByEmployeeIdAndSessionsStatus(String employeeId, SessionStatus status);
    List<AttendanceRecord> findByWorkDateBetween(LocalDate from, LocalDate to);
    @Query("{'workDate': {'$gte': ?0, '$lte': ?1}}")
    List<AttendanceRecord> findAllForWorkDateRangeInclusive(LocalDate from, LocalDate to);
}
