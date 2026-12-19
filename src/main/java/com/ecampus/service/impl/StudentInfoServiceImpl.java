package com.ecampus.service.impl;

import com.ecampus.dto.StudentAcademicRecordDTO;
import com.ecampus.dto.StudentInfoDTO;
import com.ecampus.dto.StudentSemesterResultDTO;
import com.ecampus.model.Students;
import com.ecampus.repository.StudentRegistrationsRepository;
import com.ecampus.repository.StudentSemesterResultRepository;
import com.ecampus.repository.StudentsRepository;
import com.ecampus.service.StudentInfoService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Production implementation of {@link StudentInfoService}.
 * Orchestrates data retrieval from repository layers and constructs consolidated
 * {@link StudentInfoDTO} instances for consumption by faculty and admin controllers.
 */
@Service
public class StudentInfoServiceImpl implements StudentInfoService {

    /**
     * Repository providing persistence operations for student records.
     */
    @Autowired
    private StudentsRepository studentsRepository;

    /**
     * Repository providing queries for course registrations and semester history.
     */
    @Autowired
    private StudentRegistrationsRepository registrationsRepository;

    /**
     * Repository providing queries for semester academic metrics (SPI/CPI).
     */
    @Autowired
    private StudentSemesterResultRepository resultRepository;

    /**
     * {@inheritDoc}
     */
    @Override
    public List<Students> getStudentSuggestions() {
        return studentsRepository.findByStdrowstateGreaterThanOrderByStdfirstnameAscStdlastnameAsc(0);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<Students> searchStudents(String searchType, String searchQuery) {
        if (searchQuery == null || searchQuery.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String queryStr = searchQuery.trim();
        if ("studentName".equalsIgnoreCase(searchType)) {
            return studentsRepository.getStudentInfoByName(queryStr);
        } else {
            return studentsRepository.getStudentInfoById(queryStr);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public StudentInfoDTO getStudentDetailsByInstId(String stdinstid) {
        if (stdinstid == null || stdinstid.trim().isEmpty()) {
            return null;
        }
        List<Students> results = studentsRepository.getStudentInfoById(stdinstid.trim());
        if (results == null || results.isEmpty()) {
            return null;
        }
        return buildStudentInfo(results.get(0));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public StudentInfoDTO getStudentDetails(Long studentId) {
        if (studentId == null) {
            return null;
        }
        Students student = studentsRepository.findStudent(studentId);
        if (student == null) {
            return null;
        }
        return buildStudentInfo(student);
    }

    /**
     * Helper method to assemble a {@link StudentInfoDTO} from an existing {@link Students} entity.
     * Fetches current semester, queries registration records grouped by semester name,
     * and compiles semester performance results into an indexed map.
     *
     * @param student the student entity for which records are compiled
     * @return a populated {@link StudentInfoDTO} instance
     */
    private StudentInfoDTO buildStudentInfo(Students student) {
        String currentSemester = registrationsRepository.getLatestSemesterForStudent(student.getStdid());
        if (currentSemester == null) {
            currentSemester = "N/A";
        }

        // Fetch Academic Records (Courses + Grades)
        List<StudentAcademicRecordDTO> records = registrationsRepository.getStudentAcademicRecords(student.getStdid());
        Map<String, List<StudentAcademicRecordDTO>> recordsBySemester = new LinkedHashMap<>();
        if (records != null) {
            for (StudentAcademicRecordDTO rec : records) {
                recordsBySemester.computeIfAbsent(rec.getSemesterName(), k -> new ArrayList<>()).add(rec);
            }
        }

        // Fetch Semester Performance (SPI / CPI)
        List<StudentSemesterResultDTO> performance = resultRepository.getStudentSemesterResults(student.getStdid());
        Map<String, StudentSemesterResultDTO> performanceMap = new HashMap<>();
        if (performance != null) {
            for (StudentSemesterResultDTO res : performance) {
                performanceMap.put(res.getSemesterName(), res);
            }
        }

        return new StudentInfoDTO(student, currentSemester, recordsBySemester, performanceMap);
    }
}
