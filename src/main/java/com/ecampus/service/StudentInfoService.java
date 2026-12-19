package com.ecampus.service;

import com.ecampus.dto.StudentInfoDTO;
import com.ecampus.model.Students;

import java.util.List;

/**
 * Service interface for querying student profiles and consolidating academic history.
 * Provides unified business logic for student information lookup across faculty and
 * administrative workflows.
 */
public interface StudentInfoService {

    /**
     * Retrieves all active students ordered by first and last name for autocomplete
     * and search suggestion lists.
     *
     * @return a list of active {@link Students}
     */
    List<Students> getStudentSuggestions();

    /**
     * Searches active students based on the specified search type and search query.
     *
     * @param searchType  the criteria type, either {@code "studentId"} for institute ID
     *                    or {@code "studentName"} for full/partial student name
     * @param searchQuery the query string entered by the user
     * @return a list of matching {@link Students}
     */
    List<Students> searchStudents(String searchType, String searchQuery);

    /**
     * Assembles complete student details including demographics, course registration history,
     * grades, and SPI/CPI performance results by the student's institute ID.
     *
     * @param stdinstid the institute student ID (e.g., student roll number)
     * @return a populated {@link StudentInfoDTO}, or {@code null} if no matching active student exists
     */
    StudentInfoDTO getStudentDetailsByInstId(String stdinstid);

    /**
     * Assembles complete student details including demographics, course registration history,
     * grades, and SPI/CPI performance results by the student's database primary key.
     *
     * @param studentId the unique database ID of the student
     * @return a populated {@link StudentInfoDTO}, or {@code null} if no matching active student exists
     */
    StudentInfoDTO getStudentDetails(Long studentId);
}
