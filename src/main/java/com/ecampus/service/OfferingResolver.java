package com.ecampus.service;

import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.ecampus.repository.OfferingResolverRepository;
import com.ecampus.repository.OfferingResolverRepository.ActiveTermCourse;

/**
 * Single source of truth for "which offering (termcourses row) does this student take for this
 * course in this term".
 *
 * Rules:
 *  1. ActiveTermCourses are the active offerings of (course, term).
 *  2. Student in section S: offerings linked to S; if S has none, the generic offerings (no section links).
 *  3. Student with no section: generic offerings only.
 *  4. Several equally good ActiveTermCourses is an error (never silently pick the first).
 *
 * Rollout switch: when {@code sections.enabled} is false (the default if the property is absent) the
 * resolver returns the caller-supplied legacy offering id unchanged, so behaviour is identical to
 * the pre-sections system.
 */
@Service
public class OfferingResolver {

    public static class AmbiguousOfferingException extends RuntimeException {
        public AmbiguousOfferingException(String message) {
            super(message);
        }
    }

    @Autowired
    private OfferingResolverRepository repository;

    @Value("${sections.enabled:false}")
    private boolean sectionsEnabled;

    @jakarta.annotation.PostConstruct
    void logSwitch() {
        org.slf4j.LoggerFactory.getLogger(OfferingResolver.class).info(
                "Sections feature is {} (sections.enabled={}). Section labels and routing need it set to true in application.properties.",
                sectionsEnabled ? "ENABLED" : "DISABLED", sectionsEnabled);
    }

    public boolean isSectionsEnabled() {
        return sectionsEnabled;
    }

    /**
     * @param crsid        course
     * @param trmid        term to register in
     * @param sectionId    student's section ({@code students.stdsecid}), or null
     * @param legacyTcrid  the offering the old logic would use (e.g. semestercourses.scrtcrid); returned as-is when sections are disabled
     * @return the offering id, or empty when the student has no offering of this course in this term
     * @throws AmbiguousOfferingException when more than one offering matches equally well
     */
    public Optional<Long> resolve(Long crsid, Long trmid, Long sectionId, Long legacyTcrid) {
        if (!sectionsEnabled) {
            return Optional.ofNullable(legacyTcrid);
        }
        List<ActiveTermCourse> activeTermCourses = sectionId == null
                ? repository.findGenericActiveTermCourses(crsid, trmid)
                : repository.findActiveTermCoursesForSection(crsid, trmid, sectionId);
        if (activeTermCourses.isEmpty()) {
            return Optional.empty();
        }
        int bestTier = activeTermCourses.get(0).getLinked();
        List<ActiveTermCourse> best = activeTermCourses.stream()
                .filter(c -> c.getLinked() == bestTier)
                .toList();
        if (best.size() > 1) {
            throw new AmbiguousOfferingException("More than one offering matches course " + crsid
                    + ", term " + trmid + ", section " + sectionId + ": " + best.stream().map(ActiveTermCourse::getTcrid).toList());
        }
        return Optional.of(best.get(0).getTcrid());
    }

    /**
     * Like {@link #resolve} but returns empty instead of throwing when the choice is ambiguous.
     * Used to pre-select a default for retakes, where the student can choose anyway.
     */
    public Optional<Long> resolveQuietly(Long crsid, Long trmid, Long sectionId, Long legacyTcrid) {
        try {
            return resolve(crsid, trmid, sectionId, legacyTcrid);
        } catch (AmbiguousOfferingException e) {
            return Optional.empty();
        }
    }

    /**
     * Retake pool (backlog / grade improvement / audit): every active offering of the course in the term,
     * regardless of which batch or section it was created for. The student's eligibility for the retake is
     * checked elsewhere; this only answers "which offerings can they sit in". No admin step is needed.
     * Returns empty when sections are disabled (callers then keep the legacy single offering).
     */
    public List<Long> retakePool(Long crsid, Long trmid) {
        if (!sectionsEnabled) {
            return List.of();
        }
        return repository.findAllActiveTermCourses(crsid, trmid).stream().map(ActiveTermCourse::getTcrid).toList();
    }
}
