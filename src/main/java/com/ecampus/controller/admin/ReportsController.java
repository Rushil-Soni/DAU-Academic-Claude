package com.ecampus.controller.admin;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import jakarta.servlet.http.HttpServletResponse;

import com.ecampus.dto.StudentInfoDTO;
import com.ecampus.model.Batches;
import com.ecampus.model.Programs;
import com.ecampus.model.Students;
import com.ecampus.repository.BatchesRepository;
import com.ecampus.repository.ProgramsRepository;
import com.ecampus.repository.StudentsRepository;
import com.ecampus.service.StudentInfoService;

/**
 * Controller handling administrative reports, batchwise student lists,
 * and individual student academic records viewing.
 */
@Controller
@RequestMapping("/admin/reports")
public class ReportsController {

    /**
     * Repository providing persistence operations for student records.
     */
    @Autowired
    private StudentsRepository studentsRepository;

    /**
     * Repository providing persistence operations for academic programs.
     */
    @Autowired
    private ProgramsRepository programsRepository;

    /**
     * Repository providing persistence operations for student batches.
     */
    @Autowired
    private BatchesRepository batchesRepository;

    /**
     * Service layer providing consolidated student academic history and search operations.
     */
    @Autowired
    private StudentInfoService studentInfoService;

    /**
     * Renders the program and batch selection view for batchwise student reporting.
     * When a {@code programId} is supplied, populates associated batches.
     *
     * @param programId the optional selected program database identifier
     * @param model     the Spring MVC model
     * @return the view template path for batch selection
     */
    @GetMapping("/students/batch")
    public String showProgramAndBatchSelection(@RequestParam(value = "programId", required = false) Long programId, Model model) {
        List<Programs> programs = programsRepository.findAll();
        programs.sort(Comparator.comparing(Programs::getPrgname));
        model.addAttribute("programs", programs);

        if (programId != null) {
            Programs program = programsRepository.findById(programId).orElse(null);
            if (program != null) {
                List<Batches> batches = batchesRepository.findByPrograms(program);
                batches.sort(Comparator.comparing(Batches::getBchname).reversed());
                model.addAttribute("selectedProgram", program);
                model.addAttribute("batches", batches);
            }
        }

        return "admin/batchwise-search";
    }

    /**
     * Renders the list of students enrolled in the specified program and batch.
     *
     * @param programId the database identifier of the academic program
     * @param batchId   the database identifier of the student batch
     * @param model     the Spring MVC model
     * @return the view template path for displaying the student batch list,
     *         or redirect to batch selection if the parameters are invalid
     */
    @GetMapping("/students/batch/list")
    public String viewStudents(@RequestParam("programId") Long programId,
                               @RequestParam("batchId") Long batchId,
                               Model model) {
        Programs program = programsRepository.findById(programId).orElse(null);
        Batches batch = batchesRepository.findById(batchId).orElse(null);
        if (program == null || batch == null) {
            return "redirect:/admin/reports/students/batch";
        }

        List<Students> students = studentsRepository.findByBatch(batch);
        students.sort(Comparator.comparing(Students::getStdinstid));
        model.addAttribute("program", program);
        model.addAttribute("batch", batch);
        model.addAttribute("students", students);
        return "admin/batchwise-details";
    }

    /**
     * Streams an Excel (.xlsx) file containing the list of students enrolled
     * in the specified program and batch.
     *
     * @param programId the database identifier of the academic program
     * @param batchId   the database identifier of the student batch
     * @param response  the HTTP servlet response to stream the Excel file to
     * @throws IOException if writing to the response output stream fails
     */
    @GetMapping("/students/batch/excel")
    public void downloadBatchStudentsExcel(@RequestParam("programId") Long programId,
                                           @RequestParam("batchId") Long batchId,
                                           HttpServletResponse response) throws IOException {
        Programs program = programsRepository.findById(programId).orElse(null);
        Batches batch = batchesRepository.findById(batchId).orElse(null);
        if (program == null || batch == null) {
            response.sendRedirect("/admin/reports/students/batch");
            return;
        }

        List<Students> students = studentsRepository.findByBatch(batch);
        students.sort(Comparator.comparing(Students::getStdinstid, Comparator.nullsLast(String::compareTo)));

        String safeProgram = program.getPrgname() != null ? program.getPrgname().replaceAll("[^a-zA-Z0-9_-]", "_") : "program";
        String safeBatch = batch.getBchname() != null ? batch.getBchname().replaceAll("[^a-zA-Z0-9_-]", "_") : "batch";
        String filename = String.format("students_%s_%s.xlsx", safeProgram, safeBatch);

        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader("Content-Disposition", "attachment; filename=" + filename);

        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("Students");

            Row header = sheet.createRow(0);
            String[] headers = { "Sr. No.", "Institute ID", "First Name", "Last Name", "Institute Section", "Program Section" };
            for (int i = 0; i < headers.length; i++) {
                header.createCell(i).setCellValue(headers[i]);
            }

            int rowNum = 1;
            for (Students student : students) {
                Row row = sheet.createRow(rowNum++);
                row.createCell(0).setCellValue(rowNum - 1);
                row.createCell(1).setCellValue(student.getStdinstid() != null ? student.getStdinstid() : "");
                row.createCell(2).setCellValue(student.getStdfirstname() != null ? student.getStdfirstname() : "");
                row.createCell(3).setCellValue(student.getStdlastname() != null ? student.getStdlastname() : "");
                row.createCell(4).setCellValue(student.getSectionInstitute() != null ? student.getSectionInstitute() : "");
                row.createCell(5).setCellValue(student.getSectionProgram() != null ? student.getSectionProgram() : "");
            }

            for (int i = 0; i < headers.length; i++) {
                sheet.autoSizeColumn(i);
            }

            workbook.write(response.getOutputStream());
        }
    }

    /**
     * Displays a student's full profile and academic record history when accessed
     * via the batchwise list (or via direct student ID link).
     *
     * @param stdinstid the institute student ID (roll number)
     * @param programId the optional program ID for contextual back-navigation
     * @param batchId   the optional batch ID for contextual back-navigation
     * @param model     the Spring MVC model
     * @return the view template path for the admin student info view,
     *         or redirect to batch selection if the student is not found
     */
    @GetMapping("/students/{stdinstid}")
    public String viewStudentInfo(@PathVariable("stdinstid") String stdinstid,
                                  @RequestParam(value = "programId", required = false) Long programId,
                                  @RequestParam(value = "batchId", required = false) Long batchId,
                                  Model model) {
        StudentInfoDTO info = studentInfoService.getStudentDetailsByInstId(stdinstid);
        if (info == null) {
            return "redirect:/admin/reports/students/batch";
        }

        model.addAttribute("student", info.getStudent());
        model.addAttribute("currentSemester", info.getCurrentSemester());
        model.addAttribute("recordsBySemester", info.getRecordsBySemester());
        model.addAttribute("performanceMap", info.getPerformanceMap());

        if (programId != null && batchId != null) {
            model.addAttribute("programId", programId);
            model.addAttribute("batchId", batchId);
            model.addAttribute("fromBatch", true);
        }

        return "admin/student-info";
    }

    /**
     * Provides an interface for administrators to search and view individual student
     * information directly by Student ID or Student Name.
     *
     * @param searchType  the search criteria field, defaults to {@code "studentId"}
     * @param searchQuery the search query entered by the user
     * @param model       the Spring MVC model
     * @return the view template path for admin student info
     */
    @GetMapping("/students/individual")
    public String searchIndividualStudent(
            @RequestParam(value = "searchType", required = false, defaultValue = "studentId") String searchType,
            @RequestParam(value = "searchQuery", required = false) String searchQuery,
            Model model) {

        List<Students> studentSuggestions = studentInfoService.getStudentSuggestions();
        model.addAttribute("searchType", searchType);
        model.addAttribute("searchQuery", searchQuery);
        model.addAttribute("studentSuggestions", studentSuggestions);
        model.addAttribute("fromBatch", false);

        if (searchQuery != null && !searchQuery.trim().isEmpty()) {
            List<Students> searchResults = studentInfoService.searchStudents(searchType, searchQuery);
            if (!searchResults.isEmpty()) {
                Students foundStudent = searchResults.get(0);
                StudentInfoDTO info = studentInfoService.getStudentDetailsByInstId(foundStudent.getStdinstid());
                if (info != null) {
                    model.addAttribute("student", info.getStudent());
                    model.addAttribute("currentSemester", info.getCurrentSemester());
                    model.addAttribute("recordsBySemester", info.getRecordsBySemester());
                    model.addAttribute("performanceMap", info.getPerformanceMap());
                } else {
                    model.addAttribute("errorMessage", "Unable to load student academic records.");
                }
            } else {
                model.addAttribute("errorMessage", "No student found matching the provided criteria.");
            }
        }

        return "admin/student-info";
    }

}
