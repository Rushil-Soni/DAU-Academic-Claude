package com.ecampus.service;

import com.ecampus.model.CourseTypes;
import com.ecampus.model.Students;
import com.ecampus.model.TermCourseSections;
import com.ecampus.repository.CourseTypesRepository;
import com.ecampus.repository.TermCourseSectionsRepository;
import com.ecampus.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

/**
 * Decides which section of an offering (tcrid) a student sits in.
 *
 * <ul>
 *   <li>No rows in termcourses_sections, or sections.enabled=false: legacy, unsectioned (section = null).</li>
 *   <li>The student's letter (institute or program, see {@link #basisOf}) exists in the offering: that section.</li>
 *   <li>Otherwise the 'X' row, if the offering has one.</li>
 *   <li>Otherwise: blocked, with a message the student can act on.</li>
 * </ul>
 */
@Service
public class SectionResolver {

    public enum Basis { INSTITUTE, PROGRAM }

    /** Outcome for one student and one offering. */
    public record Resolution(String section, boolean sectioned, String error) {
        public boolean ok() { return error == null; }
    }

    @Value("${sections.enabled:false}")
    private boolean enabled;

    @Autowired
    private TermCourseSectionsRepository sectionsRepository;

    @Autowired
    private CourseTypesRepository courseTypesRepository;

    @Autowired
    private UserRepository userRepository;

    public boolean isEnabled() {
        return enabled;
    }

    /**
     * A course whose course type name contains "INSTITUTE" (e.g. a future "Institute Core") uses the student's
     * institute section; every other course uses the programme section. Change the rule here only.
     */
    public Basis basisOf(Long ctpid) {
        if (ctpid == null) {
            return Basis.PROGRAM;
        }
        String name = courseTypesRepository.findById(ctpid).map(CourseTypes::getCtpname).orElse(null);
        return name != null && name.toUpperCase(Locale.ROOT).contains("INSTITUTE") ? Basis.INSTITUTE : Basis.PROGRAM;
    }

    public String studentLetter(Students s, Basis basis) {
        String v = basis == Basis.INSTITUTE ? s.getSectionInstitute() : s.getSectionProgram();
        return v == null || v.isBlank() ? null : v.trim().toUpperCase(Locale.ROOT);
    }

    public List<TermCourseSections> rows(Long tcrid) {
        return tcrid == null ? List.of() : sectionsRepository.findByTcridOrderBySection(tcrid);
    }

    /** Section of a student for a regular (core/project) registration. */
    public Resolution resolve(Students student, Long tcrid, Long ctpid) {
        if (!enabled || tcrid == null) {
            return new Resolution(null, false, null);
        }
        List<TermCourseSections> rows = rows(tcrid);
        if (rows.isEmpty()) {
            return new Resolution(null, false, null);
        }
        String letter = studentLetter(student, basisOf(ctpid));
        if (letter != null) {
            for (TermCourseSections r : rows) {
                if (letter.equals(r.getSection())) {
                    return new Resolution(letter, true, null);
                }
            }
        }
        for (TermCourseSections r : rows) {
            if (TermCourseSections.NO_SECTION.equals(r.getSection())) {
                return new Resolution(TermCourseSections.NO_SECTION, true, null);
            }
        }
        return new Resolution(null, true, letter == null
                ? "You have no section assigned for this course yet. Please contact the academic office."
                : "Your section (" + letter + ") is not offered for this course. Please contact the academic office.");
    }

    /**
     * Section for a backlog / grade-improvement / audit registration: any section of the offering.
     * The posted choice is used if it exists; with none posted, the student's own section (or the only row).
     * Returns section=null with sectioned=false for a legacy offering.
     */
    public Resolution resolveChoice(Students student, Long tcrid, Long ctpid, String posted) {
        if (!enabled || tcrid == null) {
            return new Resolution(null, false, null);
        }
        List<TermCourseSections> rows = rows(tcrid);
        if (rows.isEmpty()) {
            return new Resolution(null, false, null);
        }
        String want = posted == null || posted.isBlank() ? null : posted.trim().toUpperCase(Locale.ROOT);
        if (want != null) {
            for (TermCourseSections r : rows) {
                if (want.equals(r.getSection())) {
                    return new Resolution(want, true, null);
                }
            }
            return new Resolution(null, true, "Section " + want + " does not exist for this course.");
        }
        Resolution own = resolve(student, tcrid, ctpid);
        if (own.ok()) {
            return own;
        }
        if (rows.size() == 1) {
            return new Resolution(rows.get(0).getSection(), true, null);
        }
        return new Resolution(null, true, "Please choose a section for this course.");
    }

    /** "Section A - Dr X - Slot 2 - CEP102"; the single-offering row 'X' is shown without the word Section. */
    public String label(TermCourseSections r) {
        StringBuilder sb = new StringBuilder();
        if (!TermCourseSections.NO_SECTION.equals(r.getSection())) {
            sb.append("Section ").append(r.getSection());
        }
        if (r.getTcrfacultyid() != null && r.getTcrfacultyid() > 0) {
            String name = userRepository.findById(r.getTcrfacultyid()).map(u -> u.getUfullname()).orElse(null);
            if (name != null) {
                sb.append(sb.length() > 0 ? " - " : "").append(name);
            }
        }
        if (r.getSlot() != null) {
            sb.append(sb.length() > 0 ? " - " : "").append("Slot ").append(r.getSlot());
        }
        if (r.getRoomNo() != null && !r.getRoomNo().isBlank()) {
            sb.append(sb.length() > 0 ? " - " : "").append(r.getRoomNo());
        }
        return sb.toString();
    }

    public String labelFor(Long tcrid, String section) {
        for (TermCourseSections r : rows(tcrid)) {
            if (r.getSection().equals(section)) {
                return label(r);
            }
        }
        return null;
    }
}
