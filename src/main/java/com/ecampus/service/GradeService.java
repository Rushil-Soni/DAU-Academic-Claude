package com.ecampus.service;

import java.util.List;
import java.util.Map;
import java.util.Set;

import com.ecampus.dto.GradeChangeStatusDTO;
import com.ecampus.dto.StudentGradeDTO;
import com.ecampus.model.Grade;
import com.ecampus.dto.GradeUploadValidationResult;

public interface GradeService {

    List<Grade> getAllGrades();

    Map<String, Long> getGradeDistribution(Long tcrid, Long examTypeId);

    /** Grade counts of the whole course in the term of this offering (all sections / offerings together). */
    Map<String, Long> getCourseRollupDistribution(Long tcrid, Long examTypeId);

    List<StudentGradeDTO> getStudentGrades(Long tcrid, Long examTypeId, List<String> selectedGrades);

    void saveOrUpdateGrades(List<StudentGradeDTO> gradesList, Long tcrid, Long examTypeId);

    Long createGradeModificationRequest(Long facultyId, Long tcrid, Long examTypeId, String requestDesc,
            List<StudentGradeDTO> studentGrades);

    /**
     * Directly applies grade modifications on behalf of an administrator, updating final grades
     * in {@code ec2.egcrstt1} and logging an immediately {@code Approved} request and detail records
     * in {@code ec2.grademodrequests} and {@code ec2.grademodrequestdetails} without 2-stage approval.
     *
     * @param adminId       the user ID of the logged-in administrator
     * @param tcrid         the term-course identifier
     * @param examTypeId    the examination type identifier
     * @param requestDesc   description or audit note for the modification
     * @param studentGrades list of student grade updates (filtered by {@code selectedForUpdate})
     * @return the generated grade modification request ID
     */
    Long applyAdminGradeModification(Long adminId, Long tcrid, Long examTypeId, String requestDesc,
            List<StudentGradeDTO> studentGrades);

    String getTermName(Long termId);

    String getCourseName(Long courseId);

    List<GradeChangeStatusDTO> getGradeChangeStatuses(Long facultyId, String facultyUsername, Long tcrid);

    List<GradeChangeStatusDTO> getPendingDeanRequests();

    List<GradeChangeStatusDTO> getPendingRegistrarRequests();

    boolean processDeanAction(Long gmdid, Long deanId, String action);

    boolean processRegistrarAction(Long gmdid, Long registrarId, String action);

    boolean checkIfGradesExist(Long tcrid, Long examTypeId);

    Set<Long> getUploadedTcridSet(List<Long> tcrIds, Long examTypeId);

    List<StudentGradeDTO> getRegisteredStudentsForCourse(Long tcrid);

    GradeUploadValidationResult validateCsvGrades(List<StudentGradeDTO> csvGrades, Long tcrid);

    boolean gradesAlreadyUploaded(Long tcrid, Long examTypeId);
}
