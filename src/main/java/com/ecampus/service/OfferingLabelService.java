package com.ecampus.service;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.ecampus.model.TermCourses;
import com.ecampus.repository.TermCourseSectionsRepository;
import com.ecampus.repository.TermCoursesRepository;

/**
 * Text that tells offerings of the same course apart on faculty / dean / registrar screens.
 *
 * Rules (so legacy data looks exactly as before):
 *  - section-linked offering: " - Section 2023: A, B" (several sections are joined cleanly, grouped by batch)
 *  - generic offering: nothing, unless the course has another active offering in the same term; then " - General"
 *    so it can be told apart from the section offerings
 *  - instructor " (Name)" only when the course has several offerings in the term (it is the only thing that
 *    tells two offerings apart; for a single offering it would be noise)
 *  - never prints "null"
 */
@Service
public class OfferingLabelService {

    @Autowired
    private TermCourseSectionsRepository linksRepository;

    @Autowired
    private TermCoursesRepository termCoursesRepository;

    /** tcrid -> "2023: A, B" for offerings that have section links (generic offerings are absent). */
    public Map<Long, String> sectionLabels(Collection<Long> tcrids) {
        Map<Long, String> out = new HashMap<>();
        Collection<Long> ids = clean(tcrids);
        if (ids.isEmpty()) {
            return out;
        }
        for (Object[] row : linksRepository.findSectionLabels(ids)) {
            out.put(((Number) row[0]).longValue(), (String) row[1]);
        }
        return out;
    }

    /** tcrid -> suffix to append to "CODE - Name, Term Year" ("" when nothing needs to be added). */
    public Map<Long, String> suffixes(Collection<Long> tcrids, boolean withInstructor) {
        Map<Long, String> out = new HashMap<>();
        Collection<Long> ids = clean(tcrids);
        if (ids.isEmpty()) {
            return out;
        }
        Map<Long, String> sections = sectionLabels(ids);
        Set<Long> multi = new HashSet<>(linksRepository.findTcridsWithSiblingOfferings(ids));
        Map<Long, TermCourses> offerings = withInstructor
                ? termCoursesRepository.findAllById(ids).stream().collect(Collectors.toMap(TermCourses::getTcrid, t -> t))
                : Map.of();
        for (Long id : ids) {
            StringBuilder sb = new StringBuilder();
            String sec = sections.get(id);
            if (sec != null && !sec.isBlank()) {
                sb.append(" \u2014 Section ").append(sec);
            } else if (multi.contains(id)) {
                sb.append(" \u2014 General");
            }
            TermCourses tc = offerings.get(id);
            if (withInstructor && multi.contains(id) && tc != null && tc.getUser() != null) {
                String name = notBlank(tc.getUser().getUfullname()) ? tc.getUser().getUfullname() : tc.getUser().getUname();
                if (notBlank(name)) {
                    sb.append(" (").append(name).append(")");
                }
            }
            out.put(id, sb.toString());
        }
        return out;
    }

    public String suffix(Long tcrid, boolean withInstructor) {
        if (tcrid == null) {
            return "";
        }
        return suffixes(List.of(tcrid), withInstructor).getOrDefault(tcrid, "");
    }

    private static Collection<Long> clean(Collection<Long> ids) {
        return ids == null ? List.of() : ids.stream().filter(java.util.Objects::nonNull).collect(Collectors.toCollection(HashSet::new));
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
