package com.ecampus.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ecampus.model.BatchSections;
import com.ecampus.model.Batches;
import com.ecampus.model.TermCourseSections;
import com.ecampus.model.TermCourses;
import com.ecampus.repository.BatchSectionsRepository;
import com.ecampus.repository.BatchesRepository;
import com.ecampus.repository.TermCourseSectionsRepository;
import com.ecampus.repository.TermCoursesRepository;

/**
 * Admin-side management of which sections an offering ({@code termcourses} row) serves.
 *
 * An offering with no section links is "generic" and serves every student. Splitting a course by
 * section means creating one extra offering per instructor group and linking it to the sections it
 * teaches; students of those sections then resolve to it (see {@link OfferingResolver}).
 */
@Service
public class TermCourseSectionService {

    /** One selectable section (label like "BTech ICT 2023 - A"). */
    public record SectionOption(Long secid, String label) {}

    /** One offering of the course in the term, with the sections it serves. */
    public record OfferingRow(Long tcrid, Long facultyId, boolean generic, List<SectionOption> sections,
                              String sectionLabel, long registrations) {}

    @Autowired
    private TermCoursesRepository termCoursesRepository;

    @Autowired
    private TermCourseSectionsRepository linksRepository;

    @Autowired
    private BatchSectionsRepository sectionsRepository;

    @Autowired
    private BatchesRepository batchesRepository;

    // ------------------------------------------------------------------ reading

    /** tcrid -> "BTech ICT 2023: A, B" for every offering of the term that has section links (others are not in the map). */
    public Map<Long, String> getSectionLabels(Long termId) {
        Map<Long, List<TermCourseSections>> byOffering = linksRepository.findByTcstrmid(termId).stream()
                .collect(Collectors.groupingBy(TermCourseSections::getTcstcrid));
        Map<Long, String> labels = new HashMap<>();
        for (Map.Entry<Long, List<TermCourseSections>> e : byOffering.entrySet()) {
            labels.put(e.getKey(), labelFor(e.getValue().stream().map(TermCourseSections::getTcssecid).toList()));
        }
        return labels;
    }

    /** tcrid -> section label for every offering of every term that has section links. */
    public Map<Long, String> getAllSectionLabels() {
        Map<Long, List<TermCourseSections>> byOffering = linksRepository.findAll().stream()
                .collect(Collectors.groupingBy(TermCourseSections::getTcstcrid));
        Map<Long, String> labels = new HashMap<>();
        for (Map.Entry<Long, List<TermCourseSections>> e : byOffering.entrySet()) {
            labels.put(e.getKey(), labelFor(e.getValue().stream().map(TermCourseSections::getTcssecid).toList()));
        }
        return labels;
    }

    /** All offerings of the same course and term as the given one, including itself. */
    public List<OfferingRow> getOfferingsOfSameCourse(TermCourses offering) {
        List<OfferingRow> rows = new ArrayList<>();
        for (TermCourses tc : termCoursesRepository.findByTcrtrmidOrderByTcrid(offering.getTcrtrmid())) {
            if (!tc.getTcrcrsid().equals(offering.getTcrcrsid()) || !isActive(tc)) {
                continue;
            }
            List<Long> secids = linksRepository.findByTcstcrid(tc.getTcrid()).stream()
                    .map(TermCourseSections::getTcssecid).toList();
            List<SectionOption> options = sectionsRepository.findAllById(secids).stream()
                    .sorted((a, b) -> a.getSecname().compareTo(b.getSecname()))
                    .map(s -> new SectionOption(s.getSecid(), sectionLabel(s))).toList();
            rows.add(new OfferingRow(tc.getTcrid(), tc.getTcrfacultyid(), secids.isEmpty(), options,
                    secids.isEmpty() ? "All students without a section-specific offering" : labelFor(secids),
                    linksRepository.countRegistrations(tc.getTcrid())));
        }
        return rows;
    }

    /** Active sections of the batches that take this course in this term and are not yet linked to an offering of it. */
    public List<SectionOption> getFreeSections(TermCourses offering) {
        Set<Long> taken = linkedSectionIds(offering.getTcrcrsid(), offering.getTcrtrmid());
        return eligibleSections(offering.getTcrcrsid(), offering.getTcrtrmid()).stream()
                .filter(s -> !taken.contains(s.getSecid()))
                .map(s -> new SectionOption(s.getSecid(), sectionLabel(s)))
                .toList();
    }

    // ------------------------------------------------------------------ changes

    /**
     * Creates a new offering of the same course and term (copying marks, slot, type and status from the
     * source offering) and links it to the chosen sections. The faculty may be left empty and set later on
     * the edit page.
     */
    @Transactional
    public Long createSectionOffering(Long sourceTcrid, List<Long> secids, Long facultyId, Long adminId) {
        TermCourses source = requireActive(sourceTcrid);
        if ("ELECTIVE".equalsIgnoreCase(source.getCrstype())) {
            throw new IllegalStateException("Electives are managed per batch, not per section.");
        }
        if (secids == null || secids.isEmpty()) {
            throw new IllegalArgumentException("Select at least one section.");
        }
        List<BatchSections> sections = validateSections(source.getTcrcrsid(), source.getTcrtrmid(), secids);

        TermCourses copy = new TermCourses();
        copy.setTcrid(nextTcrid());
        copy.setTcrtrmid(source.getTcrtrmid());
        copy.setTcrcrsid(source.getTcrcrsid());
        copy.setTcrtype(source.getTcrtype());
        copy.setTcrfacultyid(facultyId);
        copy.setTcrroundlogic(source.getTcrroundlogic());
        copy.setTcrmarks(source.getTcrmarks());
        copy.setTcrstatus(source.getTcrstatus());
        copy.setTcraccessstatus(source.getTcraccessstatus());
        copy.setCrstype(source.getCrstype());
        copy.setTcrslot(source.getTcrslot());
        copy.setTcrrowstate(1L);
        copy.setTcrcreatedby(adminId != null ? adminId : 0L);
        copy.setTcrcreatedat(LocalDateTime.now());
        termCoursesRepository.saveAndFlush(copy);

        // termcoursecredits is a plain table: every offering needs its own credit row (SPI/CPI join on it)
        Long creator = adminId != null ? adminId : 0L;
        if (linksRepository.copyCredits(source.getTcrid(), copy.getTcrid(), creator) == 0) {
            linksRepository.insertCreditsFromCourse(copy.getTcrid(), copy.getTcrcrsid(), copy.getTcrmarks(), creator);
        }

        for (BatchSections s : sections) {
            linksRepository.save(link(copy, s.getSecid()));
        }
        return copy.getTcrid();
    }

    /** Lets an existing section offering also serve another section (for example the same instructor teaches A and B). */
    @Transactional
    public void linkSection(Long tcrid, Long secid) {
        TermCourses offering = requireActive(tcrid);
        if (linksRepository.findByTcstcrid(tcrid).isEmpty()) {
            throw new IllegalStateException("This is the general offering. Create a section offering instead of linking a section to it.");
        }
        validateSections(offering.getTcrcrsid(), offering.getTcrtrmid(), List.of(secid));
        linksRepository.save(link(offering, secid));
    }

    @Transactional
    public void unlinkSection(Long tcrid, Long secid) {
        requireActive(tcrid);
        List<TermCourseSections> links = linksRepository.findByTcstcrid(tcrid);
        TermCourseSections target = links.stream().filter(l -> l.getTcssecid().equals(secid)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("That section is not linked to this offering."));
        if (links.size() == 1) {
            throw new IllegalStateException("This is the last section of the offering. Delete the offering instead; "
                    + "unlinking it would turn it into a general offering for everyone.");
        }
        if (linksRepository.countRegistrations(tcrid) > 0) {
            throw new IllegalStateException("Students are already registered in this offering; sections cannot be changed.");
        }
        linksRepository.delete(target);
    }

    /** Removes a section offering that nothing refers to yet (the reverse of {@link #createSectionOffering}). */
    @Transactional
    public void deleteSectionOffering(Long tcrid) {
        requireActive(tcrid);
        if (linksRepository.findByTcstcrid(tcrid).isEmpty()) {
            throw new IllegalStateException("The general offering cannot be deleted here.");
        }
        if (linksRepository.countRegistrations(tcrid) > 0 || linksRepository.countGradeRows(tcrid) > 0) {
            throw new IllegalStateException("This offering already has registrations or grades and cannot be deleted.");
        }
        if (linksRepository.countAvailableFor(tcrid) > 0 || linksRepository.countSemesterCoursePointers(tcrid) > 0) {
            throw new IllegalStateException("This offering is still referenced by an elective availability or semester course row.");
        }
        linksRepository.deleteByTcstcrid(tcrid);
        linksRepository.deleteCredits(tcrid);
        termCoursesRepository.deleteByTcrid(tcrid);
    }

    // ------------------------------------------------------------------ helpers

    private TermCourseSections link(TermCourses offering, Long secid) {
        TermCourseSections l = new TermCourseSections();
        l.setTcstcrid(offering.getTcrid());
        l.setTcssecid(secid);
        l.setTcscrsid(offering.getTcrcrsid());
        l.setTcstrmid(offering.getTcrtrmid());
        return l;
    }

    /** Sections must be active, belong to a batch taking the course in the term, and not already serve another offering of it. */
    private List<BatchSections> validateSections(Long crsid, Long trmid, List<Long> secids) {
        Map<Long, BatchSections> eligible = new LinkedHashMap<>();
        for (BatchSections s : eligibleSections(crsid, trmid)) {
            eligible.put(s.getSecid(), s);
        }
        Set<Long> taken = linkedSectionIds(crsid, trmid);
        List<BatchSections> result = new ArrayList<>();
        for (Long secid : new HashSet<>(secids)) {
            BatchSections s = eligible.get(secid);
            if (s == null) {
                throw new IllegalArgumentException("Section " + secid
                        + " is not part of a batch that takes this course in this term.");
            }
            if (taken.contains(secid)) {
                throw new IllegalStateException("Section " + sectionLabel(s) + " already has an offering of this course in this term.");
            }
            result.add(s);
        }
        return result;
    }

    private List<BatchSections> eligibleSections(Long crsid, Long trmid) {
        List<BatchSections> sections = new ArrayList<>();
        for (Long bchid : linksRepository.findBatchIdsTakingCourse(crsid, trmid)) {
            sections.addAll(sectionsRepository.findBySecbchidAndSecrowstateGreaterThanOrderBySecname(bchid, 0L));
        }
        return sections;
    }

    private Set<Long> linkedSectionIds(Long crsid, Long trmid) {
        Set<Long> ids = new HashSet<>();
        for (TermCourseSections l : linksRepository.findByTcstrmid(trmid)) {
            if (l.getTcscrsid().equals(crsid)) {
                ids.add(l.getTcssecid());
            }
        }
        return ids;
    }

    private String labelFor(List<Long> secids) {
        Map<String, List<String>> byBatch = new LinkedHashMap<>();
        for (BatchSections s : sectionsRepository.findAllById(secids).stream()
                .sorted((a, b) -> a.getSecname().compareTo(b.getSecname())).toList()) {
            String batchName = batchesRepository.findById(s.getSecbchid()).map(Batches::getBchname).orElse("Batch " + s.getSecbchid());
            byBatch.computeIfAbsent(batchName, k -> new ArrayList<>()).add(s.getSecname());
        }
        return byBatch.entrySet().stream()
                .map(e -> e.getKey() + ": " + String.join(", ", e.getValue()))
                .collect(Collectors.joining("; "));
    }

    private String sectionLabel(BatchSections s) {
        String batchName = batchesRepository.findById(s.getSecbchid()).map(Batches::getBchname).orElse("Batch " + s.getSecbchid());
        return batchName + " - " + s.getSecname();
    }

    private TermCourses requireActive(Long tcrid) {
        TermCourses tc = termCoursesRepository.findByTcrid(tcrid);
        if (tc == null || !isActive(tc)) {
            throw new IllegalArgumentException("Term course not found.");
        }
        return tc;
    }

    private boolean isActive(TermCourses tc) {
        return tc.getTcrrowstate() != null && tc.getTcrrowstate() > 0;
    }

    private Long nextTcrid() {
        Long max = termCoursesRepository.findMaxTcrid();
        return (max == null ? 0 : max) + 1;
    }
}
