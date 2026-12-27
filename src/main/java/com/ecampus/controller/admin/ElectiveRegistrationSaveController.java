package com.ecampus.controller.admin;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.ecampus.service.AllocationUploadService;
import com.ecampus.service.AllocationUploadService.Upload;
import com.ecampus.session.SessionConstants;
import com.ecampus.util.LoggedUser;

import jakarta.servlet.http.HttpSession;

/**
 * Upload of the elective registration result. All logic lives in {@link AllocationUploadService}:
 * a normal upload is all-or-nothing; if it fails, the file and its error list stay stored so the admin can
 * come back (even after closing the browser) and either force the upload (good rows saved, bad rows skipped) or discard it.
 */
@Controller
@RequestMapping("/admin/electiveRegistrationSave")
public class ElectiveRegistrationSaveController {

    private static final String TYPE = AllocationUploadService.ELECTIVE_REG;

    @Autowired
    private AllocationUploadService uploads;

    @GetMapping
    public String showUploadPage(Model model) {
        model.addAttribute("pending", uploads.findOpen(TYPE));
        model.addAttribute("lastDone", uploads.findLastDone(TYPE));
        model.addAttribute("basePath", "/admin/electiveRegistrationSave");
        return "admin/electiveRegistrationSave";
    }

    @PostMapping("/process")
    public String processExcel(@RequestParam("file") MultipartFile file, HttpSession session, RedirectAttributes ra) {
        if (file.isEmpty()) {
            ra.addFlashAttribute("error", "Please select a file to upload.");
            return "redirect:/admin/electiveRegistrationSave";
        }
        try {
            Upload u = uploads.submit(TYPE, file.getOriginalFilename(), file.getBytes(), currentUid(session));
            if (u.isFailed()) {
                ra.addFlashAttribute("error", "The upload stopped because of " + u.getErrors().size()
                        + " problem(s). NOTHING was saved. Fix the file and upload again, or use the override below.");
            } else {
                ra.addFlashAttribute("success", "File processed: " + u.getAppliedRows() + " row(s) saved.");
            }
        } catch (Exception e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/electiveRegistrationSave";
    }

    /** Admin override. Rows with errors are skipped for good; all other rows are saved. */
    @PostMapping("/force")
    public String force(@RequestParam("id") Long id, @RequestParam(value = "confirm", required = false) String confirm,
                        RedirectAttributes ra) {
        if (confirm == null) {
            ra.addFlashAttribute("error", "Tick the confirmation box to force the upload.");
            return "redirect:/admin/electiveRegistrationSave";
        }
        try {
            Upload u = uploads.force(id);
            ra.addFlashAttribute("success", "Forced upload finished: " + u.getAppliedRows() + " row(s) saved, "
                    + u.getSkippedRows() + " row(s) skipped (listed below).");
        } catch (Exception e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/electiveRegistrationSave";
    }

    @PostMapping("/discard")
    public String discard(@RequestParam("id") Long id, RedirectAttributes ra) {
        uploads.discard(id);
        ra.addFlashAttribute("success", "The stored upload was discarded. Nothing had been saved.");
        return "redirect:/admin/electiveRegistrationSave";
    }

    private Long currentUid(HttpSession session) {
        LoggedUser user = (LoggedUser) session.getAttribute(SessionConstants.CURRENT_USER);
        return user == null ? null : user.getUID();
    }
}
