package com.ecampus.controller.faculty;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.ecampus.dto.StudentGradeDTO;
import com.ecampus.dto.StudentGradeDTOWrapper;
import com.ecampus.model.Users;
import com.ecampus.repository.UserRepository;
import com.ecampus.session.SessionConstants;
import com.ecampus.service.GradeService;
import com.ecampus.util.LoggedUser;
import com.ecampus.util.UnAuthorisedUserException;

import jakarta.servlet.http.HttpSession;

@Controller
@RequestMapping("/grades")
public class GradeModRequestController {

    @Autowired
    private GradeService gradeService;

    @Autowired
    private UserRepository userRepository;

    @InitBinder("gradeForm")
    public void initBinder(WebDataBinder binder) {
        binder.setAutoGrowNestedPaths(true);
        binder.setAutoGrowCollectionLimit(1024);
    }

    /**
     * Submits grade modifications or I-Grade revisions.
     * For faculty users, creates a 2-stage approval request (Dean -> Registrar).
     * For administrative users, applies the grade changes directly to {@code egcrstt1}
     * and records an immediately {@code Approved} modification entry.
     *
     * @param gradeWrapper       form backing wrapper containing student grade updates
     * @param deanRemark         optional remark for the Dean (faculty workflow only)
     * @param requestSource      source view identifier ({@code "MODIFY_GRADE"} or {@code "REVISE_I_GRADE"})
     * @param session            current HTTP session holding course context
     * @param redirectAttributes flash attributes for feedback messages
     * @return redirect URL to status page (faculty) or dashboard (admin)
     */
    @PostMapping("/request")
    public String submitGradeModificationRequest(
            @ModelAttribute("gradeForm") StudentGradeDTOWrapper gradeWrapper,
            @RequestParam(name = "deanRemark", required = false) String deanRemark,
            @RequestParam(name = "requestSource", required = false, defaultValue = "MODIFY_GRADE") String requestSource,
            HttpSession session,
            RedirectAttributes redirectAttributes) {

        LoggedUser currentUser = resolveCurrentUser(session);
        Long uid = currentUser.getUID();
        boolean isAdmin = currentUser.isAdmin();

        Long tcrid = (Long) session.getAttribute("TCRID");
        Long trmid = (Long) session.getAttribute("TRMID");
        Long crsid = (Long) session.getAttribute("CRSID");
        Long examTypeId = (Long) session.getAttribute("examTypeId");

        String dashboardRedirect = isAdmin ? "redirect:/admin/dashboard" : "redirect:/faculty/dashboard";
        String retryUrl = "REVISE_I_GRADE".equalsIgnoreCase(requestSource)
                ? "redirect:/grades/reviseIGrade/form"
                : "redirect:/grades/update/form";

        if (trmid == null || crsid == null || examTypeId == null) {
            redirectAttributes.addFlashAttribute("error", "Session expired or incomplete context.");
            return dashboardRedirect;
        }

        if (tcrid == null) {
            redirectAttributes.addFlashAttribute("error", "Invalid or expired course context.");
            return dashboardRedirect;
        }

        List<StudentGradeDTO> gradesToProcess = gradeWrapper.getGradesList().stream()
                .filter(StudentGradeDTO::isSelectedForUpdate)
                .collect(Collectors.toList());

        if (gradesToProcess.isEmpty()) {
            redirectAttributes.addFlashAttribute("warning", "No students were selected for grade modification.");
            return retryUrl;
        }

        boolean invalidSelectionExists = gradesToProcess.stream()
                .anyMatch(dto -> dto.getModifiedGrade() == null || dto.getModifiedGrade().isBlank());

        if (invalidSelectionExists) {
            redirectAttributes.addFlashAttribute("error", "Please select a new grade for every selected student.");
            return retryUrl;
        }

        if (isAdmin) {
            String adminDescription = "REVISE_I_GRADE".equalsIgnoreCase(requestSource)
                    ? "Admin direct I-Grade revision"
                    : "Admin direct grade modification";

            try {
                Long requestId = gradeService.applyAdminGradeModification(
                        uid,
                        tcrid,
                        examTypeId,
                        adminDescription,
                        gradesToProcess);

                redirectAttributes.addFlashAttribute("success",
                        "Grades updated directly and logged as Approved (Request ID: " + requestId + ").");
            } catch (Exception ex) {
                redirectAttributes.addFlashAttribute("error",
                        "Could not update grades: " + ex.getMessage());
                return retryUrl;
            }

            return "redirect:/admin/dashboard";
        }

        String defaultDescription = "REVISE_I_GRADE".equalsIgnoreCase(requestSource)
                ? "I Grade revision request"
                : "Grade modification request";

        String requestDescription = deanRemark == null || deanRemark.isBlank()
                ? defaultDescription
                : deanRemark;

        try {
            Long requestId = gradeService.createGradeModificationRequest(
                    uid,
                    tcrid,
                    examTypeId,
                    requestDescription,
                    gradesToProcess);

            redirectAttributes.addFlashAttribute("success",
                    "Grade modification request created successfully. Request ID: " + requestId + ".");

        } catch (Exception ex) {
            redirectAttributes.addFlashAttribute("error",
                    "Could not create grade modification request: " + ex.getMessage());
            return retryUrl;
        }

        return "redirect:/grades/approval/status";
    }

    /**
     * Resolves the authenticated {@link LoggedUser} from the HTTP session,
     * falling back to a repository lookup via Spring Security's {@link SecurityContextHolder}
     * if the session attribute is absent.
     *
     * @param session the current HTTP session
     * @return the resolved {@link LoggedUser}
     * @throws UnAuthorisedUserException if no authenticated user can be resolved
     */
    private LoggedUser resolveCurrentUser(HttpSession session) {
        LoggedUser currentUser = session == null ? null : (LoggedUser) session.getAttribute(SessionConstants.CURRENT_USER);
        if (currentUser != null && currentUser.getUID() != null) {
            return currentUser;
        }

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getName() != null) {
            Users user = userRepository.findWithName(auth.getName()).orElse(null);
            if (user != null && user.getUid() != null) {
                return new LoggedUser(user);
            }
        }
        throw new UnAuthorisedUserException();
    }
}
