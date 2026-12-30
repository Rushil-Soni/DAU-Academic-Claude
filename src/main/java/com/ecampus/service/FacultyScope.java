package com.ecampus.service;

import com.ecampus.model.TermCourseSections;
import com.ecampus.model.TermCourses;
import com.ecampus.repository.TermCourseSectionsRepository;
import com.ecampus.repository.TermCoursesRepository;
import com.ecampus.repository.UserRepository;
import com.ecampus.session.SessionConstants;
import com.ecampus.util.LoggedUser;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Who may see/grade which students of an offering (tcrid).
 *
 * <ul>
 *   <li>Legacy offering (no rows in termcourses_sections): the owner is termcourses.tcrfacultyid and sees everyone.</li>
 *   <li>Sectioned offering: a faculty member owns the offering if some section row names them, and sees only the
 *       students whose registration section is one of theirs (a row 'X' means the whole course).
 *       Registrations with a null section (legacy) are visible to every faculty member of the offering,
 *       otherwise nobody could grade them.</li>
 *   <li>Admins are never restricted. With sections.enabled=false only the legacy rule applies.</li>
 * </ul>
 */
@Service
public class FacultyScope {

    @Value("${sections.enabled:false}")
    private boolean sectionsEnabled;

    @Autowired
    private TermCourseSectionsRepository sectionsRepository;

    @Autowired
    private TermCoursesRepository termCoursesRepository;

    @Autowired
    private UserRepository userRepository;

    @PersistenceContext
    private EntityManager entityManager;

    public boolean isSectionsEnabled() {
        return sectionsEnabled;
    }

    /** The logged-in user of the current web request, or null (no request / not logged in). */
    public LoggedUser currentUser() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (!(attrs instanceof ServletRequestAttributes sra)) {
            return null;
        }
        HttpSession session = sra.getRequest().getSession(false);
        return session == null ? null : (LoggedUser) session.getAttribute(SessionConstants.CURRENT_USER);
    }

    /** Ownership check (old Phase 1.3). True when the user may work on this offering. */
    public boolean isOwner(Long tcrid, LoggedUser user) {
        if (tcrid == null || user == null) {
            return false;
        }
        if (user.isAdmin()) {
            return true;
        }
        Long uid = user.getUID();
        TermCourses tc = termCoursesRepository.findById(tcrid).orElse(null);
        if (tc == null || uid == null) {
            return false;
        }
        if (uid.equals(tc.getTcrfacultyid())) {
            return true;
        }
        return sectionsEnabled && !sectionsRepository.findByTcridAndTcrfacultyidOrderBySection(tcrid, uid).isEmpty();
    }

    public boolean isOwner(Long tcrid, HttpSession session) {
        return isOwner(tcrid, session == null ? null : (LoggedUser) session.getAttribute(SessionConstants.CURRENT_USER));
    }

    /** Sections this faculty member teaches in the offering (empty for a legacy offering or a non-teacher). */
    public Set<String> sectionsTaught(Long tcrid, Long uid) {
        if (!sectionsEnabled || tcrid == null || uid == null) {
            return Set.of();
        }
        return sectionsRepository.findByTcridAndTcrfacultyidOrderBySection(tcrid, uid).stream()
                .map(TermCourseSections::getSection)
                .collect(Collectors.toCollection(java.util.LinkedHashSet::new));
    }

    /**
     * Student institute ids the current user may see in this offering, or null when unrestricted
     * (admin, legacy offering, teaches the whole course 'X', or not a section teacher).
     */
    public Set<String> allowedStudentIds(Long tcrid) {
        LoggedUser user = currentUser();
        if (user == null || user.isAdmin() || !sectionsEnabled || tcrid == null) {
            return null;
        }
        Set<String> mine = sectionsTaught(tcrid, user.getUID());
        if (mine.isEmpty() || mine.contains(TermCourseSections.NO_SECTION)) {
            return null;
        }
        @SuppressWarnings("unchecked")
        List<Object> ids = entityManager.createNativeQuery("""
                SELECT s.stdinstid
                FROM ec2.studentregistrationcourses src
                JOIN ec2.studentregistrations sr ON src.srcsrgid = sr.srgid
                JOIN ec2.students s ON sr.srgstdid = s.stdid
                WHERE src.srctcrid = :tcrid
                  AND src.srcrowstate > 0
                  AND (src.section IS NULL OR UPPER(TRIM(src.section)) IN (:letters))
                """)
                .setParameter("tcrid", tcrid)
                .setParameter("letters", mine)
                .getResultList();
        Set<String> out = new HashSet<>();
        for (Object o : ids) {
            out.add(String.valueOf(o));
        }
        return out;
    }

    /**
     * Faculty text for a sectioned offering, or null when the offering has no section rows (legacy).
     * A section teacher sees "Dr X (Section A, B)"; anyone else sees every section's teacher.
     */
    public String sectionedFacultyDisplay(Long tcrid) {
        if (!sectionsEnabled || tcrid == null) {
            return null;
        }
        List<TermCourseSections> rows = sectionsRepository.findByTcridOrderBySection(tcrid);
        if (rows.isEmpty()) {
            return null;
        }
        LoggedUser user = currentUser();
        if (user != null && user.getUID() != null) {
            Set<String> mine = sectionsTaught(tcrid, user.getUID());
            if (!mine.isEmpty()) {
                String name = userRepository.findById(user.getUID()).map(u -> u.getUfullname()).orElse("");
                return mine.contains(TermCourseSections.NO_SECTION) ? name : name + " (Section " + String.join(", ", mine) + ")";
            }
        }
        return rows.stream()
                .map(r -> {
                    String n = r.getTcrfacultyid() == null ? null
                            : userRepository.findById(r.getTcrfacultyid()).map(u -> u.getUfullname()).orElse(null);
                    String label = TermCourseSections.NO_SECTION.equals(r.getSection()) ? "" : " (" + r.getSection() + ")";
                    return n == null ? null : n + label;
                })
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.joining(", "));
    }
}
