package com.ecampus.controller.admin;

import com.ecampus.dto.*;
import com.ecampus.model.*;
import com.ecampus.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/admin/term-courses")
public class TermCoursesController {

    @Autowired
    private TermCoursesRepository termCourseRepository;

    @Autowired
    private TermsRepository termRepository;

    @Autowired
    private AcademicYearsRepository academicYearRepository;

    @Autowired
    private CoursesRepository coursesRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TermCourseSectionsRepository sectionsRepository;

    @Autowired
    private StudentRegistrationCoursesRepository registrationCoursesRepository;

    // LIST TERM COURSES (DESC ORDER BY termId, then courseCode)
    @GetMapping
    public String listTermCourses(Model model) {
        List<Object[]> rows = termCourseRepository.getAllTermCoursesDetailsRaw();

        List<TermCoursesViewDTO> termcourses = rows.stream()
                .map(r -> new TermCoursesViewDTO(
                        (String) r[0],
                        (String) r[1],
                        (String) r[2],
                        (String) r[3],
                        (String) r[4],
                        (String) r[5],
                        r.length > 6 ? (String) r[6] : null
                )).toList();

        Map<String, Map<String, List<TermCoursesViewDTO>>> coursesByAcademicYearThenTerm =
                termcourses.stream()
                        .collect(Collectors.groupingBy(
                                TermCoursesViewDTO::ayrname,
                                LinkedHashMap::new,
                                Collectors.groupingBy(
                                        TermCoursesViewDTO::term,
                                        LinkedHashMap::new,
                                        Collectors.toList()
                                )
                        ));

        // Build a map of (ayrname, trmname) -> trmid for use in pull electives
        Map<String, Map<String, Long>> termIdMap = new LinkedHashMap<>();
        List<Object[]> termDetails = termRepository.getAllTermsDetailsRaw();
        for (Object[] row : termDetails) {
            Long trmid = ((Number) row[0]).longValue();
            String trmname = (String) row[1];
            String ayrname = (String) row[2];
            
            termIdMap.computeIfAbsent(ayrname, k -> new LinkedHashMap<>()).put(trmname, trmid);
        }

        // Find the highest trmid per term type (Autumn, Winter, Summer)
        Map<String, Long> maxTrmidByType = new HashMap<>();
        for (Map<String, Long> termNameToId : termIdMap.values()) {
            for (Map.Entry<String, Long> entry : termNameToId.entrySet()) {
                maxTrmidByType.merge(entry.getKey(), entry.getValue(), Long::max);
            }
        }
        Set<Long> latestTermIds = new HashSet<>(maxTrmidByType.values());

        // Ensure latest terms (per type) appear even if they have no courses,
        // and maintain order: ayrid DESC, trmid DESC
        Map<String, Map<String, List<TermCoursesViewDTO>>> orderedCoursesByAyrThenTerm = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, Long>> ayrEntry : termIdMap.entrySet()) {
            String ayrname = ayrEntry.getKey();
            Map<String, List<TermCoursesViewDTO>> termMap = new LinkedHashMap<>();
            for (Map.Entry<String, Long> trmEntry : ayrEntry.getValue().entrySet()) {
                String trmname = trmEntry.getKey();
                Long trmid = trmEntry.getValue();
                Map<String, List<TermCoursesViewDTO>> existing = coursesByAcademicYearThenTerm.get(ayrname);
                boolean hasCourses = existing != null && existing.containsKey(trmname);
                // Include term if it has courses, or if it's the latest for its type
                if (hasCourses || latestTermIds.contains(trmid)) {
                    List<TermCoursesViewDTO> courses = hasCourses ? existing.get(trmname) : new ArrayList<>();
                    termMap.put(trmname, courses);
                }
            }
            if (!termMap.isEmpty()) {
                orderedCoursesByAyrThenTerm.put(ayrname, termMap);
            }
        }

        model.addAttribute("coursesByAcademicYearThenTerm", orderedCoursesByAyrThenTerm);
        model.addAttribute("termIdMap", termIdMap);
        model.addAttribute("latestTermIds", latestTermIds);
        
        return "admin/termcourses";
    }

    // PULL ELECTIVES from previous year's same term
    @PostMapping("/pull-electives")
    @Transactional
    public String pullElectives(
            @RequestParam("termId") Long termId,
            RedirectAttributes redirectAttributes) {

        // 1. Get the current term
        Terms currentTerm = termRepository.findById(termId)
                .orElseThrow(() -> new RuntimeException("Term not found: " + termId));

        String termName = currentTerm.getTrmname();
        Long currentAyrid = currentTerm.getTrmayrid();

        // 2. Find previous academic year (ayrid - 1)
        Long previousAyrid = currentAyrid - 1;
        
        // Check if previous academic year exists
        AcademicYears previousAcademicYear = academicYearRepository.findById(previousAyrid).orElse(null);
        if (previousAcademicYear == null) {
            redirectAttributes.addFlashAttribute("error", "No previous academic year found");
            return "redirect:/admin/term-courses";
        }

        // 3. Find the term from previous academic year with same term name
        Terms previousTerm = termRepository.findByTrmayridAndTrmname(previousAyrid, termName);
        if (previousTerm == null) {
            redirectAttributes.addFlashAttribute("error", 
                "No " + termName + " term found in previous academic year (" + previousAcademicYear.getAyrname() + ")");
            return "redirect:/admin/term-courses";
        }

        // 4. Get all elective courses from previous term
        List<TermCourses> previousElectives = termCourseRepository.findByTcrtrmidAndCrstype(
                previousTerm.getTrmid(), "ELECTIVE");

        if (previousElectives.isEmpty()) {
            redirectAttributes.addFlashAttribute("warning", 
                "No electives found in " + termName + " of " + previousAcademicYear.getAyrname());
            return "redirect:/admin/term-courses";
        }

        // 5. Copy electives to current term (skip if already exists)
        int addedCount = 0;
        for (TermCourses prevTc : previousElectives) {
            Long crsid = prevTc.getTcrcrsid();
            
            // Check if this course already exists in current term
            boolean exists = termCourseRepository.existsByTcrtrmidAndTcrcrsid(termId, crsid);
            if (!exists) {
                // Generate new tcrid
                Long maxTcrid = termCourseRepository.findMaxTcrid();
                Long newTcrid = (maxTcrid == null ? 0 : maxTcrid) + 1;

                // Create new TermCourse entry
                TermCourses newTc = new TermCourses();
                newTc.setTcrid(newTcrid);
                newTc.setTcrtrmid(termId);
                newTc.setTcrcrsid(crsid);
                newTc.setTcrtype(prevTc.getTcrtype());
                newTc.setTcrfacultyid(prevTc.getTcrfacultyid());
                newTc.setTcrroundlogic(prevTc.getTcrroundlogic());
                newTc.setTcrmarks(prevTc.getTcrmarks());
                newTc.setTcrstatus("AVAILABLE");
                newTc.setTcraccessstatus(prevTc.getTcraccessstatus());
                newTc.setCrstype("ELECTIVE");
                newTc.setTcrslot(prevTc.getTcrslot());
                newTc.setTcrrowstate(1L);
                newTc.setTcrcreatedat(LocalDateTime.now());
                
                termCourseRepository.save(newTc);
                addedCount++;
            }
        }

        if (addedCount > 0) {
            redirectAttributes.addFlashAttribute("success", 
                addedCount + " elective(s) pulled from " + termName + " of " + previousAcademicYear.getAyrname());
        } else {
            redirectAttributes.addFlashAttribute("info", 
                "All electives from previous year already exist in current term");
        }

        return "redirect:/admin/term-courses";
    }

    // EDIT TERM COURSES PAGE
    @GetMapping("/edit")
    public String editTermCourses(@RequestParam("termId") Long termId, Model model) {
        // Get term details
        Terms term = termRepository.findById(termId)
                .orElseThrow(() -> new RuntimeException("Term not found: " + termId));
        
        AcademicYears academicYear = academicYearRepository.findById(term.getTrmayrid())
                .orElseThrow(() -> new RuntimeException("Academic Year not found"));

        // Get all faculty for the Faculty dropdown and build a map
        List<Users> allFaculty = userRepository.findAllFacultyList();
        Map<Long, String> facultyMap = allFaculty.stream()
                .collect(Collectors.toMap(Users::getUid, Users::getUfullname, (a, b) -> a));

        // Get all term courses for this term
        List<TermCourses> allTermCourses = termCourseRepository.findByTcrtrmidOrderByTcrid(termId);

        // Separate into electives and core/IP courses
        List<TermCourseEditDTO> electives = new ArrayList<>();
        List<TermCourseEditDTO> coreAndIP = new ArrayList<>();

        for (TermCourses tc : allTermCourses) {
            Courses course = tc.getCourse();
            if (course == null) continue;

            String credithours = course.getCrscreditpoints() + " (" + 
                    course.getCrslectures() + " + " + 
                    course.getCrstutorials() + " + " + 
                    course.getCrspracticals() + ")";

            // Get faculty name from map
            String facultyName = tc.getTcrfacultyid() != null ? facultyMap.get(tc.getTcrfacultyid()) : null;

            TermCourseEditDTO dto = new TermCourseEditDTO(
                    tc.getTcrid(),
                    tc.getTcrcrsid(),
                    course.getCrscode(),
                    course.getCrstitle(),
                    credithours,
                    tc.getTcrmarks(),
                    tc.getTcrfacultyid(),
                    facultyName,
                    tc.getTcrslot(),
                    tc.getCrstype()
            );

            if ("ELECTIVE".equalsIgnoreCase(tc.getCrstype())) {
                electives.add(dto);
            } else {
                coreAndIP.add(dto);
            }
        }

        // Get all courses for the Add Elective dropdown
        List<Courses> allCourses = coursesRepository.findAll();

        model.addAttribute("term", term);
        model.addAttribute("academicYear", academicYear);
        model.addAttribute("electives", electives);
        model.addAttribute("coreAndIP", coreAndIP);
        Map<Long, String> sectionSummaries = new HashMap<>();
        for (TermCourseEditDTO d : coreAndIP) {
            List<TermCourseSections> rows = sectionsRepository.findByTcridOrderBySection(d.tcrid());
            if (!rows.isEmpty()) {
                sectionSummaries.put(d.tcrid(), rows.stream()
                        .map(r -> r.getSection() + (r.getTcrfacultyid() != null && facultyMap.get(r.getTcrfacultyid()) != null
                                ? " (" + facultyMap.get(r.getTcrfacultyid()) + ")" : ""))
                        .collect(Collectors.joining(", ")));
            }
        }
        model.addAttribute("sectionSummaries", sectionSummaries);
        model.addAttribute("allCourses", allCourses);
        model.addAttribute("allFaculty", allFaculty);
        model.addAttribute("termId", termId);

        return "admin/edit-termcourses";
    }

    // SAVE TERM COURSES (batch update marks, faculty, slot)
    @PostMapping("/save")
    @Transactional
    public String saveTermCourses(
            @RequestParam("termId") Long termId,
            @RequestParam("tcrid") List<Long> tcrids,
            @RequestParam(value = "tcrmarks", required = false) List<Long> tcrmarksList,
            @RequestParam(value = "tcrfacultyid", required = false) List<Long> tcrfacultyidList,
            @RequestParam(value = "tcrslot", required = false) List<Long> tcrslotList,
            RedirectAttributes redirectAttributes) {

        for (int i = 0; i < tcrids.size(); i++) {
            Long tcrid = tcrids.get(i);
            TermCourses tc = termCourseRepository.findByTcrid(tcrid);
            if (tc == null) continue;

            Long marks = (tcrmarksList != null && i < tcrmarksList.size()) ? tcrmarksList.get(i) : null;
            Long facultyId = (tcrfacultyidList != null && i < tcrfacultyidList.size()) ? tcrfacultyidList.get(i) : null;
            Long slot = (tcrslotList != null && i < tcrslotList.size()) ? tcrslotList.get(i) : null;

            tc.setTcrmarks(marks);
            // Sectioned offerings: faculty/slot/room live in termcourses_sections (edited on the Sections page).
            if (!sectionsRepository.existsByTcrid(tcrid)) {
                tc.setTcrfacultyid(facultyId);
                tc.setTcrslot(slot);
            }
            tc.setTcrlastupdatedat(LocalDateTime.now());

            termCourseRepository.save(tc);
        }

        redirectAttributes.addFlashAttribute("success", "Term course(s) updated successfully");
        return "redirect:/admin/term-courses/edit?termId=" + termId;
    }

    // DELETE TERM COURSE (only for electives)
    @PostMapping("/delete")
    @Transactional
    public String deleteTermCourse(
            @RequestParam("tcrid") Long tcrid,
            @RequestParam("termId") Long termId,
            RedirectAttributes redirectAttributes) {

        TermCourses tc = termCourseRepository.findByTcrid(tcrid);
        if (tc == null) {
            redirectAttributes.addFlashAttribute("error", "Term course not found");
            return "redirect:/admin/term-courses/edit?termId=" + termId;
        }

        // Only allow deletion of electives
        if (!"ELECTIVE".equalsIgnoreCase(tc.getCrstype())) {
            redirectAttributes.addFlashAttribute("error", "Only elective courses can be deleted");
            return "redirect:/admin/term-courses/edit?termId=" + termId;
        }

        termCourseRepository.deleteByTcrid(tcrid);
        redirectAttributes.addFlashAttribute("success", "Elective course deleted successfully");

        return "redirect:/admin/term-courses/edit?termId=" + termId;
    }

    // SECTIONS EDITOR: slot / faculty / room per section of one offering (termcourses_sections)
    @GetMapping("/sections")
    public String editSections(@RequestParam("tcrid") Long tcrid, Model model, RedirectAttributes ra) {
        TermCourses tc = termCourseRepository.findByTcrid(tcrid);
        if (tc == null || tc.getCourse() == null) {
            ra.addFlashAttribute("error", "Term course not found");
            return "redirect:/admin/term-courses";
        }
        List<Users> allFaculty = userRepository.findAllFacultyList();
        model.addAttribute("tc", tc);
        model.addAttribute("course", tc.getCourse());
        model.addAttribute("rows", sectionsRepository.findByTcridOrderBySection(tcrid));
        model.addAttribute("allFaculty", allFaculty);
        model.addAttribute("extraRows", List.of(1, 2, 3, 4));
        model.addAttribute("termId", tc.getTcrtrmid());
        return "admin/termcourse-sections";
    }

    @PostMapping("/sections/save")
    @Transactional
    public String saveSections(@RequestParam("tcrid") Long tcrid,
                               @RequestParam(value = "section", required = false) List<String> sections,
                               @RequestParam(value = "slot", required = false) List<String> slots,
                               @RequestParam(value = "faculty", required = false) List<String> faculty,
                               @RequestParam(value = "room", required = false) List<String> rooms,
                               RedirectAttributes ra) {
        String back = "redirect:/admin/term-courses/sections?tcrid=" + tcrid;
        TermCourses tc = termCourseRepository.findByTcrid(tcrid);
        if (tc == null) {
            ra.addFlashAttribute("error", "Term course not found");
            return "redirect:/admin/term-courses";
        }
        List<TermCourseSections> wanted = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        List<String> warnings = new ArrayList<>();
        int n = sections == null ? 0 : sections.size();
        try {
            for (int i = 0; i < n; i++) {
                String raw = sections.get(i);
                if (raw == null || raw.trim().isEmpty()) {
                    continue; // blank row = nothing / remove
                }
                String letter = raw.trim().toUpperCase();
                if (!letter.matches("^[A-Z]{1,2}$")) {
                    throw new IllegalArgumentException("Section '" + raw.trim() + "' is invalid (use 1-2 letters A-Z; X = single, non-sectioned offering).");
                }
                if (!seen.add(letter)) {
                    throw new IllegalArgumentException("Section " + letter + " is listed twice.");
                }
                String slotTxt = slots != null && i < slots.size() ? slots.get(i).trim() : "";
                if (slotTxt.isEmpty()) {
                    throw new IllegalArgumentException("Section " + letter + ": slot is required.");
                }
                TermCourseSections row = new TermCourseSections();
                row.setTcrid(tcrid);
                row.setSection(letter);
                try {
                    row.setSlot(Long.valueOf(slotTxt));
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("Section " + letter + ": slot must be a number.");
                }
                String f = faculty != null && i < faculty.size() ? faculty.get(i).trim() : "";
                if (f.isEmpty()) {
                    warnings.add("Section " + letter + " has no faculty assigned.");
                } else {
                    row.setTcrfacultyid(Long.valueOf(f));
                }
                String room = rooms != null && i < rooms.size() ? rooms.get(i).trim() : "";
                if (room.length() > 10) {
                    throw new IllegalArgumentException("Section " + letter + ": room is longer than 10 characters.");
                }
                row.setRoomNo(room.isEmpty() ? null : room);
                wanted.add(row);
            }
            if (seen.contains(TermCourseSections.NO_SECTION) && seen.size() > 1) {
                throw new IllegalArgumentException("'X' (single offering) cannot be mixed with lettered sections.");
            }
            // sections being removed must have no registrations
            Map<String, TermCourseSections> existing = new HashMap<>();
            for (TermCourseSections e : sectionsRepository.findByTcridOrderBySection(tcrid)) {
                existing.put(e.getSection(), e);
                if (!seen.contains(e.getSection())
                        && registrationCoursesRepository.countActiveByTcridAndSection(tcrid, e.getSection()) > 0) {
                    throw new IllegalArgumentException("Section " + e.getSection()
                            + " has registered students and cannot be removed.");
                }
            }
            for (TermCourseSections e : existing.values()) {
                if (!seen.contains(e.getSection())) {
                    sectionsRepository.delete(e);
                }
            }
            for (TermCourseSections w : wanted) {
                TermCourseSections e = existing.get(w.getSection());
                if (e != null) {
                    w.setTcsid(e.getTcsid()); // keep the id: update in place
                }
                sectionsRepository.save(w);
            }
            if (!wanted.isEmpty()) {
                // sectioned offerings keep termcourses.tcrfacultyid = 0 (faculty lives in termcourses_sections)
                tc.setTcrfacultyid(0L);
                tc.setTcrlastupdatedat(LocalDateTime.now());
                termCourseRepository.save(tc);
            }
        } catch (IllegalArgumentException ex) {
            ra.addFlashAttribute("error", ex.getMessage());
            return back;
        }
        ra.addFlashAttribute("success", "Sections saved (" + wanted.size() + ").");
        if (!warnings.isEmpty()) {
            ra.addFlashAttribute("warnings", warnings);
        }
        return back;
    }

    // ROSTER EXPORT: registered students of one offering with their section (admin: all sections)
    @GetMapping("/sections/roster")
    public void exportRoster(@RequestParam("tcrid") Long tcrid, jakarta.servlet.http.HttpServletResponse response)
            throws java.io.IOException {
        TermCourses tc = termCourseRepository.findByTcrid(tcrid);
        if (tc == null || tc.getCourse() == null) {
            response.sendRedirect("/admin/term-courses");
            return;
        }
        List<Object[]> rows = registrationCoursesRepository.findRosterByTcrid(tcrid);
        String code = tc.getCourse().getCrscode() == null ? "course" : tc.getCourse().getCrscode().replaceAll("[^a-zA-Z0-9_-]", "_");
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader("Content-Disposition", "attachment; filename=roster_" + code + "_" + tcrid + ".xlsx");
        try (org.apache.poi.ss.usermodel.Workbook wb = new org.apache.poi.xssf.usermodel.XSSFWorkbook()) {
            org.apache.poi.ss.usermodel.Sheet sh = wb.createSheet("Roster");
            String[] heads = {"Sr. No.", "Institute ID", "Student Name", "Section", "Registration Type", "Status"};
            org.apache.poi.ss.usermodel.Row h = sh.createRow(0);
            for (int i = 0; i < heads.length; i++) h.createCell(i).setCellValue(heads[i]);
            int n = 1;
            for (Object[] r : rows) {
                org.apache.poi.ss.usermodel.Row row = sh.createRow(n);
                row.createCell(0).setCellValue(n);
                row.createCell(1).setCellValue(r[0] == null ? "" : r[0].toString());
                row.createCell(2).setCellValue(r[1] == null ? "" : r[1].toString());
                row.createCell(3).setCellValue(r[2] == null ? "-" : r[2].toString());
                row.createCell(4).setCellValue(r[3] == null ? "" : r[3].toString());
                row.createCell(5).setCellValue(r[4] == null ? "" : r[4].toString());
                n++;
            }
            for (int i = 0; i < heads.length; i++) sh.autoSizeColumn(i);
            wb.write(response.getOutputStream());
        }
    }

    // ADD ELECTIVE
    @PostMapping("/add-elective")
    @Transactional
    public String addElective(
            @RequestParam("termId") Long termId,
            @RequestParam("crsid") Long crsid,
            RedirectAttributes redirectAttributes) {

        // Check if course already exists in this term
        boolean exists = termCourseRepository.existsByTcrtrmidAndTcrcrsid(termId, crsid);
        if (exists) {
            redirectAttributes.addFlashAttribute("error", "This course already exists in this term");
            return "redirect:/admin/term-courses/edit?termId=" + termId;
        }

        // Generate new tcrid
        Long maxTcrid = termCourseRepository.findMaxTcrid();
        Long newTcrid = (maxTcrid == null ? 0 : maxTcrid) + 1;

        // Create new TermCourse entry
        TermCourses newTc = new TermCourses();
        newTc.setTcrid(newTcrid);
        newTc.setTcrtrmid(termId);
        newTc.setTcrcrsid(crsid);
        newTc.setTcrtype("REGULAR");
        newTc.setTcrroundlogic("ROUND");
        newTc.setTcrmarks(100L);
        newTc.setTcrstatus("AVAILABLE");
        newTc.setTcrcreatedby(0L);
        newTc.setTcrcreatedat(LocalDateTime.now());
        newTc.setTcrrowstate(1L);
        newTc.setCrstype("ELECTIVE");

        termCourseRepository.save(newTc);
        redirectAttributes.addFlashAttribute("success", "Elective course added successfully");

        return "redirect:/admin/term-courses/edit?termId=" + termId;
    }
}
