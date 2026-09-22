package com.klef.soa.sdp.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.klef.soa.sdp.client.StudentClient;
import com.klef.soa.sdp.dto.AttendanceSummaryDTO;
import com.klef.soa.sdp.dto.AttendanceRequestDTO;
import com.klef.soa.sdp.dto.BulkAttendanceItemDTO;
import com.klef.soa.sdp.dto.BulkAttendanceRequestDTO;
import com.klef.soa.sdp.entity.Attendence;
import com.klef.soa.sdp.exception.ResourceNotFoundException;
import com.klef.soa.sdp.repository.AttendenceRepository;

@Service
@Transactional
public class AttendenceServiceImpl implements AttendenceService {

    @Autowired
    private AttendenceRepository attendenceRepository;

    @Autowired
    private StudentClient studentClient;

    // -----------------------------------------------------------------------
    // Service-to-Service: validate student exists in Studentinformation DB
    // -----------------------------------------------------------------------
    private void verifyStudentExists(Long studentId) {
        try {
            Map<String, Object> response = studentClient.checkStudentExists(studentId);
            Boolean exists = (Boolean) response.get("exists");
            if (exists == null || !exists) {
                throw new ResourceNotFoundException(
                        "Student with ID " + studentId + " is not registered in the Student Information Service. "
                        + "Please add the student first before marking attendance.");
            }
        } catch (ResourceNotFoundException ex) {
            throw ex;
        } catch (Exception e) {
            throw new ResourceNotFoundException(
                    "Unable to verify student ID " + studentId + " with Student Information Service. "
                    + "Ensure the Student Service is running. Error: " + e.getMessage());
        }
    }

    @Override
    public Attendence markAttendance(AttendanceRequestDTO request) {
        // Inter-service check: student must exist in studentdb
        verifyStudentExists(request.getStudentId());

        // Check if attendance already marked for this student, course, and date
        attendenceRepository.findByStudentIdAndCourseCodeAndDate(
                request.getStudentId(),
                request.getCourseCode(),
                request.getDate()
        ).ifPresent(existing -> {
            throw new IllegalArgumentException("Attendance already marked for student ID "
                    + request.getStudentId() + " in course " + request.getCourseCode()
                    + " on " + request.getDate());
        });

        // Map DTO → Entity (id is NOT set — DB auto-generates it)
        Attendence attendence = new Attendence();
        attendence.setStudentId(request.getStudentId());
        attendence.setCourseCode(request.getCourseCode());
        attendence.setDate(request.getDate());
        attendence.setStatus(request.getStatus().toUpperCase());
        attendence.setRemarks(request.getRemarks());
        attendence.setMarkedBy(request.getMarkedBy());

        return attendenceRepository.save(attendence);
    }

    @Override
    public List<Attendence> markBulkAttendance(BulkAttendanceRequestDTO request) {
        List<Attendence> savedList = new ArrayList<>();
        for (BulkAttendanceItemDTO item : request.getAttendanceRecords()) {
            // Inter-service check: each student must exist in studentdb
            verifyStudentExists(item.getStudentId());

            // Check if record already exists; if so update, otherwise create new
            Attendence record = attendenceRepository.findByStudentIdAndCourseCodeAndDate(
                    item.getStudentId(),
                    request.getCourseCode(),
                    request.getDate()
            ).orElse(new Attendence());

            record.setStudentId(item.getStudentId());
            record.setCourseCode(request.getCourseCode());
            record.setDate(request.getDate());
            record.setStatus(item.getStatus().toUpperCase());
            record.setRemarks(item.getRemarks());
            record.setMarkedBy(request.getMarkedBy());

            savedList.add(attendenceRepository.save(record));
        }
        return savedList;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Attendence> getAllAttendance() {
        return attendenceRepository.findAll();
    }

    @Override
    @Transactional(readOnly = true)
    public Attendence getAttendanceById(Long id) {
        return attendenceRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Attendance record not found with ID: " + id));
    }

    @Override
    @Transactional(readOnly = true)
    public List<Attendence> getAttendanceByStudentId(Long studentId) {
        return attendenceRepository.findByStudentId(studentId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Attendence> getAttendanceByStudentIdAndCourse(Long studentId, String courseCode) {
        return attendenceRepository.findByStudentIdAndCourseCode(studentId, courseCode);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Attendence> getAttendanceByCourse(String courseCode) {
        return attendenceRepository.findByCourseCode(courseCode);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Attendence> getAttendanceByDate(LocalDate date) {
        return attendenceRepository.findByDate(date);
    }

    @Override
    @Transactional(readOnly = true)
    public AttendanceSummaryDTO getAttendanceSummary(Long studentId, String courseCode) {
        long total;
        long present;
        long absent;
        long late;
        long excused;

        if (courseCode != null && !courseCode.isEmpty()) {
            total   = attendenceRepository.countByStudentIdAndCourseCode(studentId, courseCode);
            present = attendenceRepository.countByStudentIdAndCourseCodeAndStatusIgnoreCase(studentId, courseCode, "PRESENT");
            late    = attendenceRepository.countByStudentIdAndCourseCodeAndStatusIgnoreCase(studentId, courseCode, "LATE");
            absent  = attendenceRepository.countByStudentIdAndCourseCodeAndStatusIgnoreCase(studentId, courseCode, "ABSENT");
            excused = attendenceRepository.countByStudentIdAndCourseCodeAndStatusIgnoreCase(studentId, courseCode, "EXCUSED");
        } else {
            total   = attendenceRepository.countByStudentId(studentId);
            present = attendenceRepository.countByStudentIdAndStatusIgnoreCase(studentId, "PRESENT");
            late    = attendenceRepository.countByStudentIdAndStatusIgnoreCase(studentId, "LATE");
            absent  = attendenceRepository.countByStudentIdAndStatusIgnoreCase(studentId, "ABSENT");
            excused = attendenceRepository.countByStudentIdAndStatusIgnoreCase(studentId, "EXCUSED");
        }

        long attended  = present + late;
        double percentage = 0.0;
        if (total > 0) {
            percentage = BigDecimal.valueOf((double) attended * 100.0 / total)
                    .setScale(2, RoundingMode.HALF_UP)
                    .doubleValue();
        }

        boolean eligible = percentage >= 75.0 || total == 0;
        String status = eligible ? "ELIGIBLE" : "ATTENDANCE SHORTAGE (<75%)";

        return AttendanceSummaryDTO.builder()
                .studentId(studentId)
                .courseCode(courseCode)
                .totalClasses(total)
                .classesAttended(attended)
                .classesAbsent(absent)
                .classesExcused(excused)
                .attendancePercentage(percentage)
                .examEligible(eligible)
                .eligibilityStatus(status)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public List<AttendanceSummaryDTO> getStudentsWithShortage(double thresholdPercentage) {
        Set<Long> allStudentIds = attendenceRepository.findAll().stream()
                .map(Attendence::getStudentId)
                .collect(Collectors.toSet());

        List<AttendanceSummaryDTO> shortageList = new ArrayList<>();
        for (Long sId : allStudentIds) {
            AttendanceSummaryDTO summary = getAttendanceSummary(sId, null);
            if (summary.getTotalClasses() > 0 && summary.getAttendancePercentage() < thresholdPercentage) {
                shortageList.add(summary);
            }
        }
        return shortageList;
    }

    @Override
    public Attendence updateAttendance(Long id, AttendanceRequestDTO request) {
        Attendence existing = getAttendanceById(id);
        if (request.getStatus() != null) {
            existing.setStatus(request.getStatus().toUpperCase());
        }
        if (request.getRemarks() != null) {
            existing.setRemarks(request.getRemarks());
        }
        if (request.getMarkedBy() != null) {
            existing.setMarkedBy(request.getMarkedBy());
        }
        if (request.getCourseCode() != null) {
            existing.setCourseCode(request.getCourseCode());
        }
        if (request.getDate() != null) {
            existing.setDate(request.getDate());
        }
        return attendenceRepository.save(existing);
    }

    @Override
    public void deleteAttendance(Long id) {
        Attendence existing = getAttendanceById(id);
        attendenceRepository.delete(existing);
    }
}
