package com.ecampus.controller.admin;

import com.ecampus.model.AcademicYears;
import com.ecampus.model.TermCourses;
import com.ecampus.model.Terms;
import com.ecampus.repository.AcademicYearsRepository;
import com.ecampus.repository.TermCoursesRepository;
import com.ecampus.repository.TermsRepository;
import com.ecampus.service.GlobalConstantsService;
import com.ecampus.service.GradeService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Controller providing administrative access to grade management operations
 * ("Upload Grade", "Revise I-Grade", and "Modify Grade") by Term and Course.
 * Restricts term selection to the current active term (from {@code global-constants.properties})
 * and the sequentially preceding term in the Autumn -> Winter -> Summer academic cycle,
 * and filters courses based on whether grades have already been uploaded.
 */
@Controller
@RequestMapping("/admin/grades")
public class AdminGradeController {

    private static final Long DEFAULT_EXAM_TYPE_ID = 1L;

    /**
     * Service providing global academic context constants such as the current term ID.
     */
    @Autowired
    private GlobalConstantsService globalConstantsService;

    /**
     * Repository for term lookups.
     */
    @Autowired
    private TermsRepository termsRepository;

    /**
     * Repository for academic year lookups.
     */
    @Autowired
    private AcademicYearsRepository academicYearsRepository;

    /**
     * Repository for term course offerings and assigned faculty lookups.
     */
    @Autowired
    private TermCoursesRepository termCoursesRepository;

    /**
     * Service for checking course grading status.
     */
    @Autowired
    private GradeService gradeService;

    /**
     * Represents a selectable term option for the admin term dropdown.
     *
     * @param trmid the term database ID
     * @param label display label including term name, academic year, and recency tag
     */
    public record TermOption(Long trmid, String label) {
    }

    /**
     * Displays the term and course selection page for the "Upload Grade" operation.
     *
     * @param trmid optional selected term ID
     * @param model the Spring MVC model
     * @return the view template path for term and course selection
     */
    @GetMapping("/upload")
    public String showUploadGradeSelector(
            @RequestParam(value = "trmid", required = false) Long trmid,
            Model model) {
        return handleSelectionView("upload", trmid, model);
    }

    /**
     * Displays the term and course selection page for the "Revise I-Grade" operation.
     *
     * @param trmid optional selected term ID
     * @param model the Spring MVC model
     * @return the view template path for term and course selection
     */
    @GetMapping("/revise-i-grade")
    public String showReviseIGradeSelector(
            @RequestParam(value = "trmid", required = false) Long trmid,
            Model model) {
        return handleSelectionView("revise-i-grade", trmid, model);
    }

    /**
     * Displays the term and course selection page for the "Modify Grade" operation.
     *
     * @param trmid optional selected term ID
     * @param model the Spring MVC model
     * @return the view template path for term and course selection
     */
    @GetMapping("/modify")
    public String showModifyGradeSelector(
            @RequestParam(value = "trmid", required = false) Long trmid,
            Model model) {
        return handleSelectionView("modify", trmid, model);
    }

    /**
     * General selection entry point allowing action override via request parameter.
     *
     * @param action the requested grade operation ({@code "upload"}, {@code "revise-i-grade"}, or {@code "modify"})
     * @param trmid  optional selected term ID
     * @param model  the Spring MVC model
     * @return the view template path for term and course selection
     */
    @GetMapping("/select")
    public String showGeneralSelector(
            @RequestParam(value = "action", defaultValue = "upload") String action,
            @RequestParam(value = "trmid", required = false) Long trmid,
            Model model) {
        return handleSelectionView(action, trmid, model);
    }

    /**
     * Processes the administrator's selected course and redirects to the appropriate
     * underlying grade operation handler.
     *
     * @param action             the grade action being initiated
     * @param tcrid              the selected term course database identifier
     * @param redirectAttributes flash attributes for passing messages
     * @return redirect target URL for the selected operation
     */
    @PostMapping("/proceed")
    public String proceedToGradeAction(
            @RequestParam("action") String action,
            @RequestParam(value = "tcrid", required = false) Long tcrid,
            RedirectAttributes redirectAttributes) {

        if (tcrid == null) {
            redirectAttributes.addFlashAttribute("error", "Please select a valid course.");
            return "redirect:/admin/grades/select?action=" + action;
        }

        if ("upload".equalsIgnoreCase(action)) {
            return "redirect:/grades/upload-options?tcrid=" + tcrid;
        } else if ("revise-i-grade".equalsIgnoreCase(action) || "reviseIGrade".equalsIgnoreCase(action)) {
            return "redirect:/grades/reviseIGrade?tcrid=" + tcrid;
        } else if ("modify".equalsIgnoreCase(action) || "update".equalsIgnoreCase(action)) {
            return "redirect:/grades/update?tcrid=" + tcrid;
        }

        return "redirect:/admin/dashboard";
    }

    /**
     * Populates model attributes for the term and course selection view,
     * restricting terms to the current and immediately preceding term and filtering
     * offered courses according to their grading status.
     *
     * @param action the grade action
     * @param trmid  the selected term ID (nullable on initial page load)
     * @param model  the Spring MVC model
     * @return view name {@code "admin/term-course-selection"}
     */
    private String handleSelectionView(String action, Long trmid, Model model) {
        String normalizedAction = (action == null || action.isBlank()) ? "upload" : action.toLowerCase();
        model.addAttribute("action", normalizedAction);

        switch (normalizedAction) {
            case "revise-i-grade":
                model.addAttribute("pageTitle", "Revise I-Grade - Term & Course Selection");
                model.addAttribute("actionTitle", "Revise I-Grade");
                model.addAttribute("actionButtonText", "Proceed to Revise I-Grade");
                break;
            case "modify":
                model.addAttribute("pageTitle", "Modify Grade - Term & Course Selection");
                model.addAttribute("actionTitle", "Modify Grade");
                model.addAttribute("actionButtonText", "Proceed to Modify Grade");
                break;
            case "upload":
            default:
                model.addAttribute("pageTitle", "Upload Grade - Term & Course Selection");
                model.addAttribute("actionTitle", "Upload Grade");
                model.addAttribute("actionButtonText", "Proceed to Upload Grades");
                break;
        }

        List<TermOption> selectableTerms = buildSelectableTerms();
        model.addAttribute("selectableTerms", selectableTerms);
        model.addAttribute("selectedTrmid", trmid);

        if (selectableTerms.isEmpty()) {
            model.addAttribute("errorMessage", "Current term is not configured or could not be found in the database.");
            return "admin/term-course-selection";
        }

        if (trmid != null) {
            boolean isAllowedTerm = selectableTerms.stream().anyMatch(opt -> opt.trmid().equals(trmid));
            if (!isAllowedTerm) {
                model.addAttribute("errorMessage", "Selected term is outside the permitted current/previous term range.");
                return "admin/term-course-selection";
            }

            List<TermCourses> allTermCourses = termCoursesRepository.findActiveCoursesByTermId(trmid);
            List<Long> tcrIds = allTermCourses.stream().map(TermCourses::getTcrid).toList();
            Set<Long> uploadedTcrids = gradeService.getUploadedTcridSet(tcrIds, DEFAULT_EXAM_TYPE_ID);

            boolean isUploadAction = "upload".equalsIgnoreCase(normalizedAction);
            List<TermCourses> filteredCourses = allTermCourses.stream()
                    .filter(tc -> isUploadAction
                            ? !uploadedTcrids.contains(tc.getTcrid())
                            : uploadedTcrids.contains(tc.getTcrid()))
                    .toList();

            model.addAttribute("termCourses", filteredCourses);

            if (filteredCourses.isEmpty()) {
                String warningMsg = isUploadAction
                        ? "No ungraded courses found for the selected term. Grades have already been uploaded for all offered courses."
                        : "No graded courses found for the selected term. Please upload grades first.";
                model.addAttribute("warningMessage", warningMsg);
            }
        }

        return "admin/term-course-selection";
    }

    /**
     * Resolves the 2 permitted term options: the current term from {@code global-constants.properties}
     * and the immediately preceding term in the sequential {@code Autumn -> Winter -> Summer} cycle.
     *
     * @return a list containing up to 2 {@link TermOption} entries (current term first, previous term second)
     */
    private List<TermOption> buildSelectableTerms() {
        List<TermOption> options = new ArrayList<>();
        Long currentTermId = globalConstantsService.getCurrentTermId();
        if (currentTermId == null) {
            return options;
        }

        Terms currentTerm = termsRepository.findById(currentTermId).orElse(null);
        if (currentTerm == null) {
            return options;
        }

        AcademicYears currentYear = currentTerm.getAcademicYear();
        String currentYearName = currentYear != null ? currentYear.getAyrname() : "";
        options.add(new TermOption(
                currentTerm.getTrmid(),
                formatTermLabel(currentTerm.getTrmname(), currentYearName, "Current Term")));

        Terms previousTerm = findImmediatelyPreviousTerm(currentTerm);
        if (previousTerm != null && !previousTerm.getTrmid().equals(currentTerm.getTrmid())) {
            String prevYearName = previousTerm.getAcademicYear() != null
                    ? previousTerm.getAcademicYear().getAyrname()
                    : "";
            options.add(new TermOption(
                    previousTerm.getTrmid(),
                    formatTermLabel(previousTerm.getTrmname(), prevYearName, "Previous Term")));
        }

        return options;
    }

    /**
     * Determines the term sequentially preceding the given term according to the
     * {@code Autumn -> Winter -> Summer} academic cycle.
     *
     * @param currentTerm the current {@link Terms} entity
     * @return the immediately preceding {@link Terms} entity, or {@code null} if unavailable
     */
    private Terms findImmediatelyPreviousTerm(Terms currentTerm) {
        String termName = currentTerm.getTrmname();
        AcademicYears currentYear = currentTerm.getAcademicYear();
        if (termName == null || currentYear == null || currentYear.getAyrname() == null) {
            return null;
        }

        if ("Summer".equalsIgnoreCase(termName)) {
            return termsRepository.findByYearAndTerm(currentYear.getAyrname(), "Winter");
        }
        if ("Winter".equalsIgnoreCase(termName)) {
            return termsRepository.findByYearAndTerm(currentYear.getAyrname(), "Autumn");
        }
        if ("Autumn".equalsIgnoreCase(termName)) {
            List<AcademicYears> activeYears = academicYearsRepository.findByAyrrowstateGreaterThan(0);
            activeYears.sort(Comparator.comparing(AcademicYears::getAyrname,
                    Comparator.nullsLast(Comparator.reverseOrder())));

            for (int i = 0; i < activeYears.size(); i++) {
                if (activeYears.get(i).getAyrid().equals(currentYear.getAyrid()) && i + 1 < activeYears.size()) {
                    AcademicYears previousYear = activeYears.get(i + 1);
                    return termsRepository.findByYearAndTerm(previousYear.getAyrname(), "Summer");
                }
            }
        }

        return null;
    }

    /**
     * Formats a human-readable dropdown label for a term option.
     *
     * @param termName the term name (e.g., {@code "Winter"})
     * @param yearName the academic year name (e.g., {@code "2025-26"})
     * @param tag      recency descriptor (e.g., {@code "Current Term"})
     * @return formatted label string
     */
    private String formatTermLabel(String termName, String yearName, String tag) {
        if (yearName != null && !yearName.isBlank()) {
            return String.format("%s (%s) - %s", termName, yearName, tag);
        }
        return String.format("%s - %s", termName, tag);
    }
}
