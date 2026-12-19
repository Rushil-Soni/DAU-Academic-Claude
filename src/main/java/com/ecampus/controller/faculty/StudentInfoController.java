package com.ecampus.controller.faculty;

import com.ecampus.dto.StudentInfoDTO;
import com.ecampus.model.Students;
import com.ecampus.service.StudentInfoService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/**
 * Handles faculty requests for searching and viewing student information and academic performance.
 */
@Controller
@RequestMapping("/faculty")
public class StudentInfoController {

    /**
     * Service layer providing consolidated student academic history and search operations.
     */
    @Autowired
    private StudentInfoService studentInfoService;

    /**
     * Displays student information matching the supplied search criteria (by ID or name).
     *
     * @param searchType  the field to search, such as {@code "studentId"} or {@code "studentName"}
     * @param searchQuery the student ID or name query string to search for
     * @param model       the Spring MVC model used to provide student data to the view
     * @return the faculty student information view template name
     */
    @GetMapping("/student-info")
    public String viewStudentInfoPage(
            @RequestParam(value = "searchType", required = false, defaultValue = "studentId") String searchType,
            @RequestParam(value = "searchQuery", required = false) String searchQuery,
            Model model) {

        List<Students> studentSuggestions = studentInfoService.getStudentSuggestions();

        // Keep the typed search text visible in the search bar
        model.addAttribute("searchType", searchType);
        model.addAttribute("searchQuery", searchQuery);
        model.addAttribute("studentSuggestions", studentSuggestions);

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

        return "faculty/student-info";
    }
}
