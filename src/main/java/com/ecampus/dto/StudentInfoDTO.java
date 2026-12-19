package com.ecampus.dto;

import com.ecampus.model.Students;

import java.util.List;
import java.util.Map;

/**
 * Data Transfer Object that encapsulates complete student academic record and profile information.
 * Used for displaying student profiles, registration history, and performance metrics across
 * both the faculty and admin portals.
 */
public class StudentInfoDTO {

    /**
     * The student entity containing core personal and demographic details.
     */
    private Students student;

    /**
     * The name or identifier of the student's current active semester (e.g. "Winter 2026").
     */
    private String currentSemester;

    /**
     * Course registration records grouped chronologically by semester name.
     */
    private Map<String, List<StudentAcademicRecordDTO>> recordsBySemester;

    /**
     * Academic performance metrics (SPI and CPI) mapped by semester name.
     */
    private Map<String, StudentSemesterResultDTO> performanceMap;

    /**
     * Default no-argument constructor.
     */
    public StudentInfoDTO() {
    }

    /**
     * Constructs a new {@code StudentInfoDTO} with complete student academic and profile data.
     *
     * @param student           the student entity
     * @param currentSemester   the student's current semester name
     * @param recordsBySemester course registration records mapped by semester
     * @param performanceMap    semester performance results (SPI/CPI) mapped by semester
     */
    public StudentInfoDTO(Students student, String currentSemester,
                          Map<String, List<StudentAcademicRecordDTO>> recordsBySemester,
                          Map<String, StudentSemesterResultDTO> performanceMap) {
        this.student = student;
        this.currentSemester = currentSemester;
        this.recordsBySemester = recordsBySemester;
        this.performanceMap = performanceMap;
    }

    /**
     * Retrieves the student entity.
     *
     * @return the {@link Students} record
     */
    public Students getStudent() {
        return student;
    }

    /**
     * Sets the student entity.
     *
     * @param student the {@link Students} record to set
     */
    public void setStudent(Students student) {
        this.student = student;
    }

    /**
     * Retrieves the current active semester for the student.
     *
     * @return the semester name, or {@code "N/A"} if none found
     */
    public String getCurrentSemester() {
        return currentSemester;
    }

    /**
     * Sets the current active semester name for the student.
     *
     * @param currentSemester the semester name to set
     */
    public void setCurrentSemester(String currentSemester) {
        this.currentSemester = currentSemester;
    }

    /**
     * Retrieves the academic registration records grouped by semester.
     *
     * @return a map of semester names to lists of {@link StudentAcademicRecordDTO}
     */
    public Map<String, List<StudentAcademicRecordDTO>> getRecordsBySemester() {
        return recordsBySemester;
    }

    /**
     * Sets the academic registration records grouped by semester.
     *
     * @param recordsBySemester a map of semester names to lists of {@link StudentAcademicRecordDTO}
     */
    public void setRecordsBySemester(Map<String, List<StudentAcademicRecordDTO>> recordsBySemester) {
        this.recordsBySemester = recordsBySemester;
    }

    /**
     * Retrieves the semester performance metrics mapped by semester.
     *
     * @return a map of semester names to {@link StudentSemesterResultDTO} containing SPI and CPI
     */
    public Map<String, StudentSemesterResultDTO> getPerformanceMap() {
        return performanceMap;
    }

    /**
     * Sets the semester performance metrics map.
     *
     * @param performanceMap a map of semester names to {@link StudentSemesterResultDTO}
     */
    public void setPerformanceMap(Map<String, StudentSemesterResultDTO> performanceMap) {
        this.performanceMap = performanceMap;
    }
}
