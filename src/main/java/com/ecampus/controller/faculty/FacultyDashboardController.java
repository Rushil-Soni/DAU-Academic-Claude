package com.ecampus.controller.faculty;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.ecampus.dto.StudentGradeDTO;
import com.ecampus.model.TermCourses;
import com.ecampus.model.Terms;
import com.ecampus.model.Users;
import com.ecampus.repository.StudentRegistrationCoursesRepository;
import com.ecampus.repository.TermCoursesRepository;
import com.ecampus.repository.TermsRepository;
import com.ecampus.repository.UserRepository;
import com.ecampus.service.FacultyScope;
import com.ecampus.service.FileService;
import com.ecampus.service.GradeService;
import com.ecampus.service.GlobalConstantsService;
import com.ecampus.session.SessionConstants;
import com.ecampus.util.LoggedUser;
import com.ecampus.util.UnAuthorisedUserException;
import jakarta.servlet.http.HttpSession;

@Controller
@RequestMapping("/faculty")
public class FacultyDashboardController {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private TermsRepository termsRepository;

    @Autowired
    private TermCoursesRepository termCoursesRepository;

    @Autowired
    private StudentRegistrationCoursesRepository studentRegistrationCoursesRepository;

    @Autowired
    private GradeService gradeService;

    @Autowired
    private FacultyScope facultyScope;

    @Autowired
    private GlobalConstantsService globalConstantsService;

    @Autowired
    private FileService fileService;

    @GetMapping("/dashboard")
    public String showCurrentSemesterCourses(Model model, HttpSession session) {
        LoggedUser faculty = currentFaculty(session);
        if (faculty == null) {
            return "redirect:/login";
        }

        // Long currentTermId = globalConstantsService.getCurrentTermId();
        // Terms latestTerm = currentTermId == null
        //         ? null
        //         : termsRepository.findById(currentTermId).orElse(null);
        Terms latestTerm = termsRepository.findById(51L).orElse(null);
        if (latestTerm == null) {
            model.addAttribute("faculty", facultyView(faculty));
            model.addAttribute("termCourses", List.of());
            model.addAttribute("errorMessage", "No active term found.");
            return "faculty_v2/dashboard";
        }

        List<Terms> sameYearTerms = termsRepository
                .findByAcademicYear_AyridAndTrmrowstateGreaterThanOrderByTrmnameAsc(
                        latestTerm.getAcademicYear().getAyrid(), 0);

        List<Terms> previousTermsToShow = previousTerms(latestTerm, sameYearTerms);

        Map<String, List<TermCourses>> previousCoursesByTerm = new HashMap<>();
        Map<Long, Long> previousStudentCounts = new HashMap<>();
        Map<Long, Boolean> previousGradeStatusMap = new HashMap<>();

        for (Terms previousTerm : previousTermsToShow) {
            List<TermCourses> courses = facultyCourses(previousTerm.getTrmid(), faculty.getUID());

            if (!courses.isEmpty()) {
                previousCoursesByTerm.put(previousTerm.getTrmname(), courses);
            }
        }

        for (List<TermCourses> courseList : previousCoursesByTerm.values()) {
            fillStudentCounts(courseList, previousStudentCounts);
            fillGradeStatuses(courseList, previousGradeStatusMap);
        }

        List<TermCourses> termCourses = facultyCourses(latestTerm.getTrmid(), faculty.getUID());

        Map<Long, Long> studentCounts = new HashMap<>();
        Map<Long, Boolean> gradeStatusMap = new HashMap<>();

        fillStudentCounts(termCourses, studentCounts);
        Map<Long, String> sectionLabels = sectionLabels(termCourses, faculty.getUID(), studentCounts);
        fillGradeStatuses(termCourses, gradeStatusMap);

        model.addAttribute("faculty", facultyView(faculty));
        model.addAttribute("latestTerm", latestTerm);
        model.addAttribute("termCourses", termCourses);
        model.addAttribute("studentCounts", studentCounts);
        model.addAttribute("sectionLabels", sectionLabels);
        model.addAttribute("previousTerms", previousTermsToShow);
        model.addAttribute("previousTermNames", previousTermsToShow.stream()
                .map(Terms::getTrmname)
                .collect(Collectors.joining(", ")));
        model.addAttribute("previousCoursesByTerm", previousCoursesByTerm);
        model.addAttribute("previousStudentCounts", previousStudentCounts);
        model.addAttribute("gradeStatusMap", gradeStatusMap);
        model.addAttribute("prevGradeStatusMap", previousGradeStatusMap);

        return "faculty_v2/dashboard";
    }

    @GetMapping("/change-password")
    public String changePassword(HttpSession session) {
        if (currentFaculty(session) == null) {
            return "redirect:/login";
        }

        return "faculty/change-password";
    }

    @PostMapping("/change-password")
    public String changePassword(@RequestParam String newPassword,
            @RequestParam String confirmPassword,
            HttpSession session,
            RedirectAttributes redirectAttributes) {

        LoggedUser faculty = currentFaculty(session);
        if (faculty == null) {
            return "redirect:/login";
        }

        String pattern = "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)(?=.*[@$!%*?&]).{8,}$";

        if (!newPassword.equals(confirmPassword)) {
            redirectAttributes.addFlashAttribute("error", "Passwords do not match");
            return "redirect:/faculty/change-password";
        }

        if (!newPassword.matches(pattern)) {
            redirectAttributes.addFlashAttribute("error",
                    "Password must have 8+ chars, uppercase, lowercase, number and special character");
            return "redirect:/faculty/change-password";
        }

        Users facultyEntity = userRepository.findById(faculty.getUID()).orElse(null);
        if (facultyEntity == null) {
            redirectAttributes.addFlashAttribute("error", "Faculty account not found");
            return "redirect:/faculty/change-password";
        }

        facultyEntity.setPassword(passwordEncoder.encode(newPassword));
        userRepository.save(facultyEntity);

        redirectAttributes.addFlashAttribute("success", "Password changed successfully");
        return "redirect:/faculty/change-password";
    }

    @GetMapping("/grade-statistics")
    public String showGradeStatistics(@RequestParam(required = false) Long tcrid,
            Model model,
            HttpSession session) {

        LoggedUser faculty = currentFaculty(session);
        if (faculty == null) {
            return "redirect:/login";
        }

        // Terms latestTerm = termsRepository.findLatestMinusThree(0);
        Terms latestTerm = termsRepository.findById(35L).orElse(null);
        if (latestTerm != null) {
            model.addAttribute("courses",
                    facultyCourses(latestTerm.getTrmid(), faculty.getUID()));
        }

        final Long selected = (tcrid != null && !facultyScope.isOwner(tcrid, faculty)) ? null : tcrid;
        if (tcrid != null && selected == null) {
            model.addAttribute("error", "You do not have permission to view statistics for this course.");
        }

        if (selected != null) {
            termCoursesRepository.findById(selected).ifPresent(tc -> {
                // own sections (what this faculty member teaches) and, when sectioned, the whole course
                model.addAttribute("gradeStats",
                        gradeService.getGradeDistribution(selected, 1L));
                Set<String> mine = facultyScope.sectionsTaught(selected, faculty.getUID());
                if (!mine.isEmpty()) {
                    model.addAttribute("sectionsTaught", String.join(", ", mine));
                    model.addAttribute("courseGradeStats",
                            gradeService.getCourseGradeDistribution(selected, 1L));
                }
                model.addAttribute("selectedTcrid", selected);
                model.addAttribute("courseName", tc.getCourse().getCrsname());
            });
        }

        return "faculty_v2/grade_statistics";
    }

    @GetMapping("/registrations")
    public String showCourseRegistrations(@RequestParam Long tcrid,
            Model model,
            HttpSession session) {

        LoggedUser faculty = currentFaculty(session);
        if (faculty == null) {
            return "redirect:/login";
        }

        TermCourses course = termCoursesRepository.findById(tcrid).orElse(null);
        if (course == null) {
            model.addAttribute("error", "Invalid course selected.");
            return "faculty_v2/course_registrations";
        }

        if (course.getTcrfacultyid() != null && !facultyScope.isOwner(tcrid, faculty)) {
            model.addAttribute("error", "You do not have permission to view registrations for this course.");
            return "faculty_v2/course_registrations";
        }

        model.addAttribute("course", course);
        List<Object[]> registeredStudents = studentRegistrationCoursesRepository.findRegisteredStudentsByTcrid(tcrid);
        Set<String> allowedIds = facultyScope.allowedStudentIds(tcrid);
        if (allowedIds != null && registeredStudents != null) {
            // row[1] = stdinstid; faculty see only the students of the sections they teach
            registeredStudents = registeredStudents.stream()
                    .filter(r -> allowedIds.contains(String.valueOf(r[1])))
                    .collect(Collectors.toList());
        }
        if (registeredStudents == null || registeredStudents.isEmpty()) {
            model.addAttribute("warning", "No registered students found for this course.");
        }
        model.addAttribute("registeredStudents", registeredStudents);

        return "faculty_v2/course_registrations";
    }

    /** CSV roster of the students the faculty member may see in this offering (own sections only). */
    @GetMapping("/registrations/export")
    public void exportRegistrations(@RequestParam Long tcrid, HttpSession session,
                                    jakarta.servlet.http.HttpServletResponse response) throws java.io.IOException {
        LoggedUser faculty = currentFaculty(session);
        if (faculty == null || !facultyScope.isOwner(tcrid, faculty)) {
            response.sendError(403);
            return;
        }
        Set<String> allowed = facultyScope.allowedStudentIds(tcrid);
        response.setContentType("text/csv");
        response.setHeader("Content-Disposition", "attachment; filename=registrations_" + tcrid + ".csv");
        java.io.PrintWriter w = response.getWriter();
        w.println("Institute ID,Student Name,Section,Registration Type");
        for (Object[] r : studentRegistrationCoursesRepository.findRosterByTcrid(tcrid)) {
            if (allowed != null && !allowed.contains(String.valueOf(r[0]))) {
                continue;
            }
            w.println(r[0] + ",\"" + String.valueOf(r[1]).replace("\"", "\"\"") + "\"," + (r[2] == null ? "" : r[2]) + "," + (r[3] == null ? "" : r[3]));
        }
    }

    @GetMapping("/get-courses")
    @ResponseBody
    public List<Map<String, Object>> getCourses(@RequestParam String year,
            @RequestParam String termName,
            HttpSession session) {

        LoggedUser faculty = currentFaculty(session);
        if (faculty == null) {
            return List.of();
        }

        Terms term = termsRepository.findByYearAndTerm(year, termName);
        if (term == null) {
            return List.of();
        }

        List<Map<String, Object>> result = new ArrayList<>();

        for (TermCourses tc : termCoursesRepository.findFacultyCoursesInTerm(term.getTrmid(), faculty.getUID())) {
            Map<String, Object> map = new HashMap<>();
            map.put("id", tc.getTcrid());
            map.put("name", tc.getCourse().getCrsname() + " (" + tc.getCourse().getCrscode() + ")");
            result.add(map);
        }

        return result;
    }

    @GetMapping("/past-courses")
    public String pastCoursesForm(HttpSession session, Model model) {
        if (currentFaculty(session) == null) {
            return "redirect:/login";
        }

        model.addAttribute("academicYears", termsRepository.findAllAcademicYears());
        return "faculty_v2/past_courses_form";
    }

    @PostMapping("/past-courses")
    public String pastCoursesResult(@RequestParam Long tcrid,
            @RequestParam String termName,
            @RequestParam String year,
            Model model) {

        TermCourses tc = termCoursesRepository.findById(tcrid).orElse(null);
        if (tc == null) {
            model.addAttribute("error", "Invalid Course");
            return "faculty_v2/past_courses_form";
        }

        List<Object[]> students = new ArrayList<>();

        for (StudentGradeDTO grade : gradeService.getStudentGrades(
                tcrid,
                1L,
                List.of("AA", "AB", "BB", "BC", "CC", "CD", "DD", "F", "I", "NULL"))) {

            students.add(new Object[] {
                    grade.getStudentId(),
                    grade.getStudentName(),
                    grade.getGrade(),
                    "-"
            });
        }

        model.addAttribute("students", students);
        model.addAttribute("courseName", tc.getCourse().getCrsname());
        model.addAttribute("termName", termName);
        model.addAttribute("year", year);

        return "faculty_v2/past_courses";
    }

    @GetMapping("/upload-course")
    public String uploadCourseForm(Model model, HttpSession session) {
        LoggedUser faculty = currentFaculty(session);
        if (faculty == null) {
            return "redirect:/login";
        }

        // Terms latestTerm = termsRepository.findLatestMinusThree(0);
        Terms latestTerm = termsRepository.findById(35L).orElse(null);
        if (latestTerm == null) {
            model.addAttribute("errorMessage", "No active term found.");
            return "faculty_v2/upload_course";
        }

        model.addAttribute("courses",
                termCoursesRepository.findFacultyCoursesInTerm(latestTerm.getTrmid(), faculty.getUID()));
        model.addAttribute("currentTerm", latestTerm);
        model.addAttribute("academicYear", latestTerm.getAcademicYear());

        return "faculty_v2/upload_course";
    }

    @GetMapping("/uploadCourseFile")
    public String uploadCourseFileForm() {
        return "redirect:/faculty/upload-course";
    }

    @PostMapping("/upload-course")
    @ResponseBody
    public Map<String, Object> uploadCourse(@RequestParam("file") MultipartFile file,
            @RequestParam Long tcrid,
            @RequestParam String courseCode,
            HttpSession session) {

        Map<String, Object> response = new HashMap<>();

        LoggedUser faculty = currentFaculty(session);
        if (faculty == null) {
            response.put("success", false);
            response.put("message", "Session expired. Please login again.");
            return response;
        }

        try {
            TermCourses tc = termCoursesRepository.findById(tcrid).orElse(null);

            if (tc == null || (tc.getTcrfacultyid() != null && !tc.getTcrfacultyid().equals(faculty.getUID()))) {
                response.put("success", false);
                response.put("message", "You do not have permission to upload for this course.");
                return response;
            }

            return fileService.uploadCoursePdf(file, tcrid, courseCode);

        } catch (Exception ex) {
            response.put("success", false);
            response.put("message", ex.getMessage());
            return response;
        }
    }

    private LoggedUser currentFaculty(HttpSession session) {

        LoggedUser user = (LoggedUser) session.getAttribute(SessionConstants.CURRENT_USER);

        if (user == null) {
            throw new UnAuthorisedUserException();
        }

        if (!user.isFaculty()) {
            return null;
        }

        return user;
    }

    private Map<String, Object> facultyView(LoggedUser faculty) {
        Map<String, Object> view = new HashMap<>();
        view.put("uid", faculty.getUID());
        view.put("uname", faculty.getUserName());
        view.put("univId", faculty.getUnivId());
        view.put("uemail", faculty.getUserEmail());
        return view;
    }

    private List<Terms> previousTerms(Terms latestTerm, List<Terms> sameYearTerms) {
        List<Terms> previousTerms = new ArrayList<>();
        String current = latestTerm.getTrmname();

        for (Terms term : sameYearTerms) {
            String name = term.getTrmname();

            if ("Autumn".equalsIgnoreCase(current)
                    && ("Summer".equalsIgnoreCase(name) || "Winter".equalsIgnoreCase(name))) {
                previousTerms.add(term);
            } else if ("Summer".equalsIgnoreCase(current)
                    && ("Autumn".equalsIgnoreCase(name) || "Winter".equalsIgnoreCase(name))) {
                previousTerms.add(term);
            } else if ("Winter".equalsIgnoreCase(current) && "Autumn".equalsIgnoreCase(name)) {
                previousTerms.add(term);
            }
        }

        return previousTerms;
    }

    private void fillStudentCounts(List<TermCourses> courses, Map<Long, Long> target) {
        if (courses == null || courses.isEmpty()) {
            return;
        }

        List<Long> tcrIds = courses.stream()
                .map(TermCourses::getTcrid)
                .toList();

        for (Object[] row : termCoursesRepository.countStudentsForTermCourses(tcrIds)) {
            target.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
        }
    }

    private void fillGradeStatuses(List<TermCourses> courses, Map<Long, Boolean> target) {
        if (courses == null || courses.isEmpty()) {
            return;
        }

        List<Long> tcrIds = courses.stream()
                .map(TermCourses::getTcrid)
                .toList();

        Set<Long> uploadedTcrIds = gradeService.getUploadedTcridSet(tcrIds, 1L);

        for (TermCourses tc : courses) {
            target.put(tc.getTcrid(), uploadedTcrIds.contains(tc.getTcrid()));
        }
    }

    /** Offerings a faculty member teaches in a term; includes sectioned offerings when sections are enabled. */
    private List<TermCourses> facultyCourses(Long trmid, Long facultyId) {
        return facultyScope.isSectionsEnabled()
                ? termCoursesRepository.findFacultyCoursesInTermWithSections(trmid, facultyId)
                : termCoursesRepository.findFacultyCoursesInTerm(trmid, facultyId);
    }

    /**
     * One card per offering: lists the sections this person teaches ("Section A, B") and, for a person who
     * teaches only some sections, replaces the whole-course student count by the count of those sections.
     */
    private Map<Long, String> sectionLabels(List<TermCourses> courses, Long facultyId, Map<Long, Long> studentCounts) {
        Map<Long, String> labels = new HashMap<>();
        if (!facultyScope.isSectionsEnabled()) {
            return labels;
        }
        for (TermCourses tc : courses) {
            Set<String> mine = facultyScope.sectionsTaught(tc.getTcrid(), facultyId);
            if (mine.isEmpty() || mine.contains("X")) {
                continue;
            }
            labels.put(tc.getTcrid(), "Section " + String.join(", ", mine));
            Set<String> ids = facultyScope.allowedStudentIds(tc.getTcrid());
            if (ids != null) {
                studentCounts.put(tc.getTcrid(), (long) ids.size());
            }
        }
        return labels;
    }
}
