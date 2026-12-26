package com.ecampus.controller.admin;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.ecampus.model.Courses;
import com.ecampus.model.TermCourses;
import com.ecampus.model.Terms;
import com.ecampus.model.Users;
import com.ecampus.repository.TermCoursesRepository;
import com.ecampus.repository.TermsRepository;
import com.ecampus.repository.UserRepository;
import com.ecampus.service.TermCourseSectionService;

/**
 * Admin page to see and change which sections each offering of one course (in one term) serves:
 * create a section offering with its own instructor, link/unlink sections, delete an unused section offering.
 */
@Controller
@RequestMapping("/admin/term-courses/sections")
public class TermCourseSectionsController {

    @Autowired
    private TermCourseSectionService sectionService;

    @Autowired
    private TermCoursesRepository termCoursesRepository;

    @Autowired
    private TermsRepository termsRepository;

    @Autowired
    private UserRepository userRepository;

    @GetMapping
    public String showSections(@RequestParam("tcrid") Long tcrid, Model model, RedirectAttributes redirectAttributes) {
        TermCourses offering = termCoursesRepository.findByTcrid(tcrid);
        if (offering == null) {
            redirectAttributes.addFlashAttribute("error", "Term course not found");
            return "redirect:/admin/term-courses";
        }
        Courses course = offering.getCourse();
        Terms term = termsRepository.findById(offering.getTcrtrmid()).orElse(null);
        List<Users> allFaculty = userRepository.findAllFacultyList();

        model.addAttribute("offering", offering);
        model.addAttribute("course", course);
        model.addAttribute("term", term);
        model.addAttribute("isElective", "ELECTIVE".equalsIgnoreCase(offering.getCrstype()));
        model.addAttribute("offerings", sectionService.getOfferingsOfSameCourse(offering));
        model.addAttribute("freeSections", sectionService.getFreeSections(offering));
        model.addAttribute("allFaculty", allFaculty);
        model.addAttribute("facultyNames", allFaculty.stream()
                .collect(java.util.stream.Collectors.toMap(Users::getUid, Users::getUfullname, (a, b) -> a)));
        return "admin/term-course-sections";
    }

    @PostMapping("/create")
    public String create(@RequestParam("tcrid") Long tcrid,
                         @RequestParam(value = "secids", required = false) List<Long> secids,
                         @RequestParam(value = "facultyId", required = false) Long facultyId,
                         Authentication authentication,
                         RedirectAttributes redirectAttributes) {
        try {
            Long newTcrid = sectionService.createSectionOffering(tcrid, secids, facultyId, adminId(authentication));
            redirectAttributes.addFlashAttribute("success", "Section offering created (id " + newTcrid + ").");
        } catch (Exception ex) {
            redirectAttributes.addFlashAttribute("error", ex.getMessage());
        }
        return back(tcrid);
    }

    @PostMapping("/link")
    public String link(@RequestParam("tcrid") Long tcrid,
                       @RequestParam("secid") Long secid,
                       @RequestParam("returnTcrid") Long returnTcrid,
                       RedirectAttributes redirectAttributes) {
        try {
            sectionService.linkSection(tcrid, secid);
            redirectAttributes.addFlashAttribute("success", "Section linked to the offering.");
        } catch (Exception ex) {
            redirectAttributes.addFlashAttribute("error", ex.getMessage());
        }
        return back(returnTcrid);
    }

    @PostMapping("/unlink")
    public String unlink(@RequestParam("tcrid") Long tcrid,
                         @RequestParam("secid") Long secid,
                         @RequestParam("returnTcrid") Long returnTcrid,
                         RedirectAttributes redirectAttributes) {
        try {
            sectionService.unlinkSection(tcrid, secid);
            redirectAttributes.addFlashAttribute("success", "Section removed from the offering.");
        } catch (Exception ex) {
            redirectAttributes.addFlashAttribute("error", ex.getMessage());
        }
        return back(returnTcrid);
    }

    @PostMapping("/delete")
    public String delete(@RequestParam("tcrid") Long tcrid,
                         @RequestParam("returnTcrid") Long returnTcrid,
                         RedirectAttributes redirectAttributes) {
        try {
            sectionService.deleteSectionOffering(tcrid);
            redirectAttributes.addFlashAttribute("success", "Section offering deleted.");
            // the deleted offering's own page no longer exists
            if (tcrid.equals(returnTcrid)) {
                return "redirect:/admin/term-courses";
            }
        } catch (Exception ex) {
            redirectAttributes.addFlashAttribute("error", ex.getMessage());
        }
        return back(returnTcrid);
    }

    private String back(Long tcrid) {
        return "redirect:/admin/term-courses/sections?tcrid=" + tcrid;
    }

    private Long adminId(Authentication authentication) {
        if (authentication != null && authentication.getName() != null) {
            Long uid = userRepository.findUidByUname(authentication.getName());
            return uid != null ? uid : 0L;
        }
        return 0L;
    }
}
