package com.ecampus.service;

import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.ecampus.repository.OfferingResolverRepository;
import com.ecampus.repository.OfferingResolverRepository.OfferingCandidate;

/**
 * Single source of truth for "which offering (termcourses row) does this student take for this
 * course in this term".
 *
 * Rules:
 *  1. Candidates are the active offerings of (course, term).
 *  2. Student in section S: offerings linked to S; if S has none, the generic offerings (no section links).
 *  3. Student with no section: generic offerings only.
 *  4. Several equally good candidates is an error (never silently pick the first).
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
        List<OfferingCandidate> candidates = sectionId == null
                ? repository.findGenericCandidates(crsid, trmid)
                : repository.findCandidatesForSection(crsid, trmid, sectionId);
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        int bestTier = candidates.get(0).getLinked();
        List<OfferingCandidate> best = candidates.stream()
                .filter(c -> c.getLinked() == bestTier)
                .toList();
        if (best.size() > 1) {
            throw new AmbiguousOfferingException("More than one offering matches course " + crsid
                    + ", term " + trmid + ", section " + sectionId + ": " + best.stream().map(OfferingCandidate::getTcrid).toList());
        }
        return Optional.of(best.get(0).getTcrid());
    }
}
