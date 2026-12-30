package com.ecampus.controller.faculty;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.SessionAttributes;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.ecampus.dto.GradeChangeStatusDTO;
import com.ecampus.dto.GradeUploadValidationResult;
import com.ecampus.dto.StudentGradeDTO;
import com.ecampus.dto.StudentGradeDTOWrapper;
import com.ecampus.model.Courses;
import com.ecampus.model.Grade;
import com.ecampus.model.TermCourses;
import com.ecampus.repository.TermCoursesRepository;
import com.ecampus.session.SessionConstants;
import com.ecampus.service.FileService;
import com.ecampus.service.GradeService;
import com.ecampus.util.LoggedUser;
import com.ecampus.util.UnAuthorisedUserException;

import jakarta.servlet.http.HttpSession;

@Controller
@RequestMapping("/grades")
@SessionAttributes("gradeForm")
public class GradeController {

    @Autowired
    private GradeService gradeService;

    @Autowired
    private FileService fileService;

    @Autowired
    private TermCoursesRepository termCourseRepository;

    @Autowired
    private com.ecampus.service.FacultyScope facultyScope;

    @GetMapping("/view")
    public String viewGrades(@RequestParam Long tcrid, HttpSession session, ModelMap model) {
        TermCourses tc = termCourseRepository.findById(tcrid).orElse(null);
        if (tc == null || !facultyScope.isOwner(tcrid, session)) {
            return resolveDashboardRedirect(session);
        }

        Long crsid = tc.getTcrcrsid();
        Long trmid = tc.getTcrtrmid();
        session.setAttribute("CRSID", crsid);
        session.setAttribute("TRMID", trmid);
        session.setAttribute("examTypeId", 1L);
        session.setAttribute("TCRID", tcrid);

        Courses course = tc.getCourse();
        model.addAttribute("studentGrades", gradeService.getStudentGrades(tcrid, 1L,
                List.of("AA", "AB", "BB", "BC", "CC", "CD", "DD", "F", "I", "NULL")));
        model.addAttribute("CourseName", gradeService.getCourseName(crsid));
        model.addAttribute("CourseCode", course == null ? "" : course.getCrscode());
        model.addAttribute("TermName", gradeService.getTermName(trmid));
        model.addAttribute("SectionInfo", facultyScope.sectionedFacultyDisplay(tcrid));
        return "faculty_v2/view_grade";
    }

    @GetMapping("/upload-options")
    public String showUploadOptions(@RequestParam Long tcrid, HttpSession session, ModelMap model) {
        if (!facultyScope.isOwner(tcrid, session)) {
            return resolveDashboardRedirect(session);
        }
        model.addAttribute("tcrid", tcrid);
        TermCourses tc = termCourseRepository.findById(tcrid).orElse(null);
        if (tc != null) {
            model.addAttribute("TermName", gradeService.getTermName(tc.getTcrtrmid()));
            model.addAttribute("CourseName", gradeService.getCourseName(tc.getTcrcrsid()));
            model.addAttribute("FacultyName", resolveFacultyName(tc));
        }
        return "faculty_v2/upload_options";
    }

    @GetMapping("/upload")
    public String prepareUpload(@RequestParam Long tcrid,
            HttpSession session,
            RedirectAttributes redirectAttributes) {

        TermCourses tc = termCourseRepository.findById(tcrid).orElse(null);

        if (tc == null || !facultyScope.isOwner(tcrid, session)) {
            redirectAttributes.addFlashAttribute("error", "Invalid course selected.");
            return resolveDashboardRedirect(session);
        }

        Long examTypeId = 1L;

        if (gradeService.gradesAlreadyUploaded(tcrid, examTypeId)) {
            redirectAttributes.addFlashAttribute("error",
                    "Grades have already been uploaded for this course. Re-upload is not allowed. Please use the grade modification process if changes are required.");
            return resolveDashboardRedirect(session);
        }

        session.setAttribute("TCRID", tcrid);
        session.setAttribute("CRSID", tc.getTcrcrsid());
        session.setAttribute("TRMID", tc.getTcrtrmid());
        session.setAttribute("examTypeId", examTypeId);

        return "redirect:/grades/upload/form";
    }

    @GetMapping("/upload/form")
    public String showUploadForm(ModelMap model,
            HttpSession session,
            RedirectAttributes redirectAttributes) {

        Long crsid = (Long) session.getAttribute("CRSID");
        Long trmid = (Long) session.getAttribute("TRMID");
        Long examTypeId = (Long) session.getAttribute("examTypeId");
        Long tcrid = currentTcrid(session);

        if (crsid == null || trmid == null || examTypeId == null || tcrid == null) {
            redirectAttributes.addFlashAttribute("error", "Session expired or incomplete course context.");
            return resolveDashboardRedirect(session);
        }

        if (gradeService.gradesAlreadyUploaded(tcrid, examTypeId)) {
            redirectAttributes.addFlashAttribute("error",
                    "Grades have already been uploaded for this course. Re-upload is not allowed. Please use the grade modification process if changes are required.");
            return resolveDashboardRedirect(session);
        }

        List<StudentGradeDTO> registeredStudents = gradeService.getRegisteredStudentsForCourse(tcrid);
        if (registeredStudents.isEmpty()) {
            redirectAttributes.addFlashAttribute("error",
                    "No registered students found for this course. Grade entry cannot be opened.");
            return resolveDashboardRedirect(session);
        }

        StudentGradeDTOWrapper gradeForm = new StudentGradeDTOWrapper();
        gradeForm.setGradesList(registeredStudents);

        model.addAttribute("TermName", gradeService.getTermName(trmid));
        model.addAttribute("CourseName", gradeService.getCourseName(crsid));
        model.addAttribute("FacultyName", resolveFacultyName(termCourseRepository.findById(tcrid).orElse(null)));
        model.addAttribute("grades", gradeService.getAllGrades());
        model.addAttribute("gradeForm", gradeForm);

        return "faculty_v2/upload_grade";
    }

    @PostMapping("/upload")
    public String saveGrades(@ModelAttribute("gradeForm") StudentGradeDTOWrapper gradeWrapper,
            HttpSession session,
            RedirectAttributes redirectAttributes) {

        Long tcrid = currentTcrid(session);
        Long examTypeId = (Long) session.getAttribute("examTypeId");

        if (tcrid == null || examTypeId == null) {
            redirectAttributes.addFlashAttribute("error", "Session expired or incomplete context.");
            return resolveDashboardRedirect(session);
        }

        if (gradeService.gradesAlreadyUploaded(tcrid, examTypeId)) {
            redirectAttributes.addFlashAttribute("error",
                    "Grades have already been uploaded for this course. Re-upload is not allowed. Please use the grade modification process if changes are required.");
            return resolveDashboardRedirect(session);
        }

        List<StudentGradeDTO> gradesToProcess = gradeWrapper.getGradesList().stream()
                .filter(dto -> dto.getModifiedGrade() != null && !dto.getModifiedGrade().isBlank())
                .collect(Collectors.toList());

        if (gradesToProcess.isEmpty()) {
            redirectAttributes.addFlashAttribute("warning", "No grades were entered.");
            return "redirect:/grades/upload/form";
        }

        GradeUploadValidationResult validation = gradeService.validateCsvGrades(gradesToProcess, tcrid);

        if (validation.getValidGrades().isEmpty()) {
            redirectAttributes.addFlashAttribute("error",
                    "No valid registered students were found for grade upload.");
            return "redirect:/grades/upload/form";
        }

        gradeService.saveOrUpdateGrades(validation.getValidGrades(), tcrid, examTypeId);

        redirectAttributes.addFlashAttribute("success",
                "Grades uploaded successfully for " + validation.getValidCount() + " registered student(s).");

        return resolveDashboardRedirect(session);
    }

    @PostMapping("/uploadcsv")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> previewCsv(@RequestParam("file") MultipartFile file,
            HttpSession session) throws Exception {

        Map<String, Object> response = new HashMap<>();

        Long tcrid = currentTcrid(session);
        Long examTypeId = (Long) session.getAttribute("examTypeId");

        if (tcrid == null || examTypeId == null) {
            response.put("message", "Session expired or incomplete course context.");
            return ResponseEntity.badRequest().body(response);
        }

        if (gradeService.gradesAlreadyUploaded(tcrid, examTypeId)) {
            response.put("message",
                    "Grades have already been uploaded for this course. Re-upload is not allowed. Please use the grade modification process if changes are required.");
            return ResponseEntity.badRequest().body(response);
        }

        if (!fileService.hasCsvFormat(file)) {
            response.put("message", "Please upload a CSV file.");
            return ResponseEntity.badRequest().body(response);
        }

        List<StudentGradeDTO> parsed = fileService.csvToStudentGradeDTOs(file.getInputStream());

        GradeUploadValidationResult validation = gradeService.validateCsvGrades(parsed, tcrid);

        response.put("message", "CSV parsed and validated successfully.");
        response.put("validation", validation);
        response.put("gradesList", validation.getValidGrades());

        return ResponseEntity.ok(response);
    }

    @PostMapping("/savecsv")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> saveCsv(@RequestBody List<StudentGradeDTO> grades,
            HttpSession session) {

        Map<String, Object> response = new HashMap<>();

        Long tcrid = currentTcrid(session);
        Long examTypeId = (Long) session.getAttribute("examTypeId");

        if (tcrid == null || examTypeId == null) {
            response.put("message", "Session expired or incomplete context.");
            return ResponseEntity.badRequest().body(response);
        }

        if (gradeService.gradesAlreadyUploaded(tcrid, examTypeId)) {
            response.put("message",
                    "Grades have already been uploaded for this course. Re-upload is not allowed. Please use the grade modification process if changes are required.");
            return ResponseEntity.badRequest().body(response);
        }

        GradeUploadValidationResult validation = gradeService.validateCsvGrades(grades, tcrid);

        if (validation.getValidGrades().isEmpty()) {
            response.put("message", "No valid registered students were found in the uploaded CSV.");
            response.put("validation", validation);
            return ResponseEntity.badRequest().body(response);
        }

        gradeService.saveOrUpdateGrades(validation.getValidGrades(), tcrid, examTypeId);

        response.put("message",
                "Grades saved successfully for " + validation.getValidCount()
                        + " registered student(s). "
                        + validation.getMissingGradeCount()
                        + " registered student(s) did not have grades in the CSV. "
                        + validation.getUnregisteredCount()
                        + " uploaded student(s) were not registered and were skipped.");

        response.put("validation", validation);

        return ResponseEntity.ok(response);
    }

    @GetMapping("/update")
    public String prepareUpdate(@RequestParam Long tcrid, HttpSession session) {
        TermCourses tc = termCourseRepository.findById(tcrid).orElse(null);
        if (tc == null || !facultyScope.isOwner(tcrid, session)) {
            return resolveDashboardRedirect(session);
        }

        session.setAttribute("TCRID", tcrid);
        session.setAttribute("CRSID", tc.getTcrcrsid());
        session.setAttribute("TRMID", tc.getTcrtrmid());
        session.setAttribute("examTypeId", 1L);

        return "redirect:/grades/update/form";
    }

    @GetMapping("/update/form")
    public String showUpdateForm(ModelMap model, HttpSession session) {
        Long crsid = (Long) session.getAttribute("CRSID");
        Long trmid = (Long) session.getAttribute("TRMID");
        Long examTypeId = (Long) session.getAttribute("examTypeId");
        if (crsid == null || trmid == null || examTypeId == null) {
            return resolveDashboardRedirect(session);
        }

        Long tcrid = currentTcrid(session);
        if (tcrid == null) {
            return resolveDashboardRedirect(session);
        }

        List<StudentGradeDTO> studentGrades = gradeService.getStudentGrades(tcrid, examTypeId,
                List.of("AA", "AB", "BB", "BC", "CC", "CD", "DD", "F")).stream()
                .filter(dto -> dto.getGrade() != null && !"NULL".equalsIgnoreCase(dto.getGrade()))
                .collect(Collectors.toList());

        StudentGradeDTOWrapper gradeForm = new StudentGradeDTOWrapper();
        gradeForm.setGradesList(studentGrades);
        model.addAttribute("TermName", gradeService.getTermName(trmid));
        model.addAttribute("CourseName", gradeService.getCourseName(crsid));
        model.addAttribute("FacultyName", resolveFacultyName(termCourseRepository.findById(tcrid).orElse(null)));
        model.addAttribute("grades", gradeService.getAllGrades());
        model.addAttribute("gradeForm", gradeForm);
        return "faculty_v2/modify_grade";
    }

    @GetMapping("/chart-data")
    @ResponseBody
    public ResponseEntity<List<StudentGradeDTO>> getChartData(HttpSession session) {
        Long crsid = (Long) session.getAttribute("CRSID");
        Long trmid = (Long) session.getAttribute("TRMID");
        Long examTypeId = (Long) session.getAttribute("examTypeId");
        if (crsid == null || trmid == null || examTypeId == null) {
            return ResponseEntity.badRequest().build();
        }
        Long tcrid = currentTcrid(session);
        if (tcrid == null) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok(gradeService.getStudentGrades(tcrid, examTypeId,
                List.of("AA", "AB", "BB", "BC", "CC", "CD", "DD", "F")));
    }

    @GetMapping("/reviseIGrade")
    public String prepareRevise(@RequestParam Long tcrid, HttpSession session) {
        return prepareUpdate(tcrid, session).replace("/update/form", "/reviseIGrade/form");
    }

    @GetMapping("/reviseIGrade/form")
    public String showReviseForm(ModelMap model, HttpSession session) {
        Long crsid = (Long) session.getAttribute("CRSID");
        Long trmid = (Long) session.getAttribute("TRMID");
        Long examTypeId = (Long) session.getAttribute("examTypeId");
        if (crsid == null || trmid == null || examTypeId == null) {
            return resolveDashboardRedirect(session);
        }

        Long tcrid = currentTcrid(session);
        if (tcrid == null) {
            return resolveDashboardRedirect(session);
        }

        StudentGradeDTOWrapper gradeForm = new StudentGradeDTOWrapper();
        gradeForm.setGradesList(gradeService.getStudentGrades(tcrid, examTypeId, List.of("I")).stream()
                .filter(dto -> "I".equalsIgnoreCase(dto.getGrade()))
                .collect(Collectors.toList()));
        model.addAttribute("TermName", gradeService.getTermName(trmid));
        model.addAttribute("CourseName", gradeService.getCourseName(crsid));
        model.addAttribute("FacultyName", resolveFacultyName(termCourseRepository.findById(tcrid).orElse(null)));
        model.addAttribute("grades", gradeService.getAllGrades());
        model.addAttribute("gradeForm", gradeForm);
        return "faculty_v2/revise_IGrade";
    }

    @GetMapping("/approval/status")
    public String viewStatus(@RequestParam(name = "tcrid", required = false) Long tcrid,
            ModelMap model, HttpSession session) {
        if (tcrid != null) {
            termCourseRepository.findById(tcrid).ifPresent(tc -> {
                session.setAttribute("CRSID", tc.getTcrcrsid());
                session.setAttribute("TRMID", tc.getTcrtrmid());
                session.setAttribute("TCRID", tc.getTcrid());
            });
        }

        Long crsid = (Long) session.getAttribute("CRSID");
        Long trmid = (Long) session.getAttribute("TRMID");
        Long facultyId = currentUserId(session);
        if (crsid == null || trmid == null || facultyId == null) {
            return resolveDashboardRedirect(session);
        }

        Long resolvedTcrid = tcrid == null ? currentTcrid(session) : tcrid;
        List<GradeChangeStatusDTO> statuses = resolvedTcrid == null ? new ArrayList<>()
                : gradeService.getGradeChangeStatuses(facultyId, facultyId.toString(), resolvedTcrid);

        model.addAttribute("statuses", statuses);
        model.addAttribute("courseName", gradeService.getCourseName(crsid));
        model.addAttribute("termName", gradeService.getTermName(trmid));
        model.addAttribute("isDean", false);
        model.addAttribute("isRegistrar", false);
        return "faculty_v2/grade_approval";
    }

    @GetMapping("/approval/dean")
    public String viewPendingDeanRequests(ModelMap model, HttpSession session) {
        Long userId = currentUserId(session);
        if (userId == null || !userId.equals(1150L)) {
            return "redirect:/accessDenied";
        }
        model.addAttribute("statuses", gradeService.getPendingDeanRequests());
        model.addAttribute("courseName", "Pending Dean Approvals");
        model.addAttribute("termName", "");
        model.addAttribute("isDean", true);
        model.addAttribute("isRegistrar", false);
        return "faculty_v2/grade_approval";
    }

    @GetMapping("/approval/registrar")
    public String viewPendingRegistrarRequests(ModelMap model, HttpSession session) {
        Long userId = currentUserId(session);
        if (userId == null || !userId.equals(20L)) {
            return "redirect:/accessDenied";
        }
        model.addAttribute("statuses", gradeService.getPendingRegistrarRequests());
        model.addAttribute("courseName", "Pending Registrar Approvals");
        model.addAttribute("termName", "");
        model.addAttribute("isDean", false);
        model.addAttribute("isRegistrar", true);
        return "faculty_v2/grade_approval";
    }

    @PostMapping("/approval/dean/action")
    public String deanAction(@RequestParam Long gmdid, @RequestParam String action,
            HttpSession session, RedirectAttributes redirectAttributes) {
        Long deanId = currentUserId(session);
        if (deanId == null || !deanId.equals(1150L)) {
            redirectAttributes.addFlashAttribute("error", "Unauthorized access");
            return "redirect:/accessDenied";
        }
        gradeService.processDeanAction(gmdid, deanId, action);
        return "redirect:/grades/approval/dean";
    }

    @PostMapping("/approval/registrar/action")
    public String registrarAction(@RequestParam Long gmdid, @RequestParam String action,
            HttpSession session, RedirectAttributes redirectAttributes) {
        Long registrarId = currentUserId(session);
        if (registrarId == null || !registrarId.equals(20L)) {
            redirectAttributes.addFlashAttribute("error", "Unauthorized access");
            return "redirect:/accessDenied";
        }
        gradeService.processRegistrarAction(gmdid, registrarId, action);
        return "redirect:/grades/approval/registrar";
    }

    private Long currentTcrid(HttpSession session) {
        Long tcrid = (Long) session.getAttribute("TCRID");

        if (tcrid != null) {
            return tcrid;
        }

        Long crsid = (Long) session.getAttribute("CRSID");
        Long trmid = (Long) session.getAttribute("TRMID");

        if (crsid == null || trmid == null) {
            return null;
        }

        // A course can have several offerings in a term (e.g. one per section); only fall back to
        // (course, term) when it is unambiguous. Normally TCRID is already in the session.
        List<Long> candidates = termCourseRepository.findTcridsByCrsidAndTrmid(crsid, trmid);
        Long resolvedTcrid = candidates.size() == 1 ? candidates.get(0) : null;

        if (resolvedTcrid != null) {
            session.setAttribute("TCRID", resolvedTcrid);
        }

        return resolvedTcrid;
    }

    private Long currentUserId(HttpSession session) {
        LoggedUser currentUser = (LoggedUser) session.getAttribute(SessionConstants.CURRENT_USER);
        if (currentUser == null) {
            throw new UnAuthorisedUserException();
        }

        return currentUser.getUID();
    }

    /**
     * Resolves the appropriate dashboard redirect URL using {@link LoggedUser#isAdmin()} from the
     * HTTP session, falling back to Spring Security authorities if the session attribute is absent.
     *
     * @param session the current HTTP session
     * @return redirect path string
     */
    private String resolveDashboardRedirect(HttpSession session) {
        LoggedUser currentUser = session == null ? null : (LoggedUser) session.getAttribute(SessionConstants.CURRENT_USER);
        if (currentUser != null) {
            return currentUser.isAdmin() ? "redirect:/admin/dashboard" : "redirect:/faculty/dashboard";
        }
        org.springframework.security.core.Authentication auth =
                org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getAuthorities().stream().anyMatch(a -> "ADMIN".equalsIgnoreCase(a.getAuthority()))) {
            return "redirect:/admin/dashboard";
        }
        return "redirect:/faculty/dashboard";
    }

    /**
     * Resolves the display name of the faculty member assigned to a term course.
     *
     * @param tc the {@link TermCourses} entity
     * @return the faculty member's full name, or {@code "Not Assigned"} if unavailable
     */
    private String resolveFacultyName(TermCourses tc) {
        if (tc != null) {
            String sectioned = facultyScope.sectionedFacultyDisplay(tc.getTcrid());
            if (sectioned != null && !sectioned.isBlank()) {
                return sectioned;
            }
        }
        if (tc != null && tc.getUser() != null && tc.getUser().getUfullname() != null
                && !tc.getUser().getUfullname().isBlank()) {
            return tc.getUser().getUfullname();
        }
        return "Not Assigned";
    }
}
