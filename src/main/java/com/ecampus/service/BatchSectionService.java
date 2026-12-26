package com.ecampus.service;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.ecampus.dto.master.SectionSummaryDTO;
import com.ecampus.dto.master.StudentImportResult;
import com.ecampus.model.BatchSections;
import com.ecampus.model.Batches;
import com.ecampus.model.Students;
import com.ecampus.repository.BatchSectionsRepository;
import com.ecampus.repository.BatchesRepository;
import com.ecampus.repository.StudentsRepository;

/**
 * Creation and maintenance of the sections (A, B, C...) of a batch and the assignment of students
 * to them. Sections belong to a batch for its whole program, so a section is only ever soft-deleted
 * (and only while nothing uses it).
 */
@Service
public class BatchSectionService {

    private static final Pattern SECTION_NAME = Pattern.compile("^[A-Z0-9]{1,10}$");

    @Autowired
    private BatchSectionsRepository sectionsRepository;

    @Autowired
    private BatchesRepository batchesRepository;

    @Autowired
    private StudentsRepository studentsRepository;

    // ------------------------------------------------------------------ reading

    public List<BatchSections> getActiveSections(Long bchid) {
        return sectionsRepository.findBySecbchidAndSecrowstateGreaterThanOrderBySecname(bchid, 0L);
    }

    public List<SectionSummaryDTO> getSectionSummaries(Long bchid) {
        List<SectionSummaryDTO> rows = new ArrayList<>();
        for (BatchSections s : getActiveSections(bchid)) {
            rows.add(new SectionSummaryDTO(s.getSecid(), s.getSecname(), s.getSeccapacity(),
                    sectionsRepository.countStudents(s.getSecid()),
                    sectionsRepository.countOfferings(s.getSecid())));
        }
        return rows;
    }

    /** secid -> secname for the active sections of a batch (used to label students). */
    public Map<Long, String> getSectionNames(Long bchid) {
        Map<Long, String> names = new HashMap<>();
        for (BatchSections s : getActiveSections(bchid)) {
            names.put(s.getSecid(), s.getSecname());
        }
        return names;
    }

    public long countActiveSections(Long bchid) {
        return sectionsRepository.countBySecbchidAndSecrowstateGreaterThan(bchid, 0L);
    }

    public long countUnassigned(Long bchid) {
        return studentsRepository.findByStdbchidAndStdsecidIsNullAndStdrowstateGreaterThan(bchid, 0L).size();
    }

    // ------------------------------------------------------------------ section maintenance

    /** @return a warning text when the section capacities exceed the batch intake, else null */
    @Transactional
    public String createSection(Long bchid, String rawName, Integer capacity, Long adminId) {
        Batches batch = requireBatch(bchid);
        String name = normaliseName(rawName);
        validateCapacity(capacity);

        Optional<BatchSections> existing = sectionsRepository.findBySecbchidAndSecname(bchid, name);
        BatchSections section;
        if (existing.isPresent()) {
            section = existing.get();
            if (section.getSecrowstate() != null && section.getSecrowstate() > 0) {
                throw new IllegalArgumentException("Section '" + name + "' already exists in this batch.");
            }
            section.setSecrowstate(1L); // bring back a section that was soft-deleted earlier
        } else {
            section = new BatchSections();
            section.setSecbchid(bchid);
            section.setSecname(name);
            section.setSecrowstate(1L);
            section.setSeccreatedby(adminId != null ? adminId : 0L);
            section.setSeccreatedat(LocalDateTime.now());
        }
        section.setSeccapacity(capacity);
        section.setSeclastupdatedby(adminId != null ? adminId : 0L);
        section.setSeclastupdatedat(LocalDateTime.now());
        sectionsRepository.save(section);
        return capacityWarning(batch);
    }

    /** @return a warning text when the section capacities exceed the batch intake, else null */
    @Transactional
    public String updateSection(Long bchid, Long secid, String rawName, Integer capacity, Long adminId) {
        Batches batch = requireBatch(bchid);
        BatchSections section = requireSection(bchid, secid);
        String name = normaliseName(rawName);
        validateCapacity(capacity);

        if (!name.equals(section.getSecname())) {
            if (sectionsRepository.existsBySecbchidAndSecname(bchid, name)) {
                throw new IllegalArgumentException("A section named '" + name + "' already exists in this batch.");
            }
            section.setSecname(name);
        }
        section.setSeccapacity(capacity);
        section.setSeclastupdatedby(adminId != null ? adminId : 0L);
        section.setSeclastupdatedat(LocalDateTime.now());
        sectionsRepository.save(section);
        return capacityWarning(batch);
    }

    @Transactional
    public void deleteSection(Long bchid, Long secid, Long adminId) {
        BatchSections section = requireSection(bchid, secid);
        long students = sectionsRepository.countStudents(secid);
        long offerings = sectionsRepository.countOfferings(secid);
        if (students > 0 || offerings > 0) {
            throw new IllegalStateException("Section " + section.getSecname() + " cannot be removed: it has "
                    + students + " student(s) and " + offerings + " course offering(s) linked to it.");
        }
        section.setSecrowstate(0L);
        section.setSeclastupdatedby(adminId != null ? adminId : 0L);
        section.setSeclastupdatedat(LocalDateTime.now());
        sectionsRepository.save(section);
    }

    // ------------------------------------------------------------------ student assignment

    /**
     * Sets or clears one student's section. Changing an existing assignment needs {@code force}
     * because sections are meant to stay fixed for the whole program (registrations and grades of the
     * student are not moved).
     */
    @Transactional
    public void assignStudent(Long bchid, Long stdid, Long secid, boolean force, Long adminId) {
        Students student = studentsRepository.findById(stdid)
                .orElseThrow(() -> new IllegalArgumentException("Student not found."));
        if (student.getStdbchid() == null || !student.getStdbchid().equals(bchid)) {
            throw new IllegalArgumentException("Student does not belong to this batch.");
        }
        if (secid != null) {
            requireSection(bchid, secid);
        }
        boolean changing = student.getStdsecid() != null && !student.getStdsecid().equals(secid);
        if (changing && !force) {
            throw new IllegalStateException("Student already has a section. Tick 'correct an existing assignment' to change it.");
        }
        applySection(student, secid, adminId);
    }

    /**
     * Assigns sections from a CSV with the columns {@code stdinstid, section}. Only students of this
     * batch are accepted. With {@code dryRun} nothing is saved and the result shows what would happen.
     */
    @Transactional
    public StudentImportResult assignFromCsv(MultipartFile file, Long bchid, boolean force, boolean dryRun, Long adminId) {
        requireBatch(bchid);
        StudentImportResult result = new StudentImportResult();
        if (file == null || file.isEmpty()) {
            return fail(result, "Please select a non-empty CSV file to upload.");
        }
        String filename = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        if (!filename.endsWith(".csv")) {
            return fail(result, "Uploaded file is not a CSV. Please upload a .csv file.");
        }

        Map<String, Students> byInstId = new HashMap<>();
        for (Students s : studentsRepository.findActiveStudentsByBatchId(bchid)) {
            byInstId.put(s.getStdinstid().toLowerCase(Locale.ROOT), s);
        }
        Map<String, BatchSections> byName = new HashMap<>();
        for (BatchSections s : getActiveSections(bchid)) {
            byName.put(s.getSecname(), s);
        }
        Map<String, Boolean> seen = new HashMap<>();

        int rowNum = 1;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8));
             CSVParser parser = new CSVParser(reader, CSVFormat.DEFAULT.builder()
                     .setHeader().setSkipHeaderRecord(true).setIgnoreHeaderCase(true).setTrim(true).build())) {
            for (CSVRecord record : parser) {
                rowNum++;
                result.setTotalRows(result.getTotalRows() + 1);
                String instId = column(record, "stdinstid", "studentid", "student_id", "instid", "id");
                String sectionName = column(record, "section", "stdsection", "sec", "secname");

                if (instId == null || instId.isBlank()) {
                    rowError(result, "Row " + rowNum + ": stdinstid is missing.");
                    continue;
                }
                instId = instId.trim();
                if (seen.put(instId.toLowerCase(Locale.ROOT), Boolean.TRUE) != null) {
                    rowError(result, "Row " + rowNum + ": Student '" + instId + "' appears more than once in the file.");
                    continue;
                }
                Students student = byInstId.get(instId.toLowerCase(Locale.ROOT));
                if (student == null) {
                    rowError(result, "Row " + rowNum + ": Student '" + instId + "' is not an active student of this batch.");
                    continue;
                }
                if (sectionName == null || sectionName.isBlank()) {
                    rowError(result, "Row " + rowNum + ": section is missing for student '" + instId + "'.");
                    continue;
                }
                BatchSections section = byName.get(sectionName.trim().toUpperCase(Locale.ROOT));
                if (section == null) {
                    rowError(result, "Row " + rowNum + ": Section '" + sectionName.trim() + "' does not exist in this batch (student '" + instId + "').");
                    continue;
                }
                if (student.getStdsecid() != null && !student.getStdsecid().equals(section.getSecid()) && !force) {
                    rowError(result, "Row " + rowNum + ": Student '" + instId + "' already has a section; tick 'correct existing assignments' to change it.");
                    continue;
                }
                if (!dryRun) {
                    applySection(student, section.getSecid(), adminId);
                }
                result.setSuccessCount(result.getSuccessCount() + 1);
                result.addSuccess(instId + " -> " + section.getSecname());
            }
        } catch (Exception e) {
            rowError(result, "Error reading CSV file: " + e.getMessage());
        }
        return result;
    }

    /**
     * Distributes the batch's students that have no section over its active sections.
     * BLOCKS: contiguous blocks by institute id (first sections take the remainder).
     * ROUND_ROBIN: 1st student to A, 2nd to B, ... and around again.
     * Students who already have a section are never moved.
     */
    @Transactional
    public StudentImportResult autoSplit(Long bchid, String mode, boolean dryRun, Long adminId) {
        requireBatch(bchid);
        StudentImportResult result = new StudentImportResult();
        List<BatchSections> sections = getActiveSections(bchid);
        if (sections.isEmpty()) {
            return fail(result, "Create the sections of this batch first.");
        }
        List<Students> unassigned = new ArrayList<>();
        for (Students s : studentsRepository.findActiveStudentsByBatchId(bchid)) { // ordered by institute id
            if (s.getStdsecid() == null) {
                unassigned.add(s);
            }
        }
        if (unassigned.isEmpty()) {
            return fail(result, "Every student of this batch already has a section.");
        }
        int k = sections.size();
        int n = unassigned.size();
        boolean roundRobin = "ROUND_ROBIN".equalsIgnoreCase(mode);
        int base = n / k;
        int extra = n % k;
        int index = 0;
        for (int i = 0; i < n; i++) {
            BatchSections target;
            if (roundRobin) {
                target = sections.get(i % k);
            } else {
                // first 'extra' sections get base+1 students
                while (index < k && i >= blockEnd(index, base, extra)) {
                    index++;
                }
                target = sections.get(Math.min(index, k - 1));
            }
            Students student = unassigned.get(i);
            if (!dryRun) {
                applySection(student, target.getSecid(), adminId);
            }
            result.setTotalRows(result.getTotalRows() + 1);
            result.setSuccessCount(result.getSuccessCount() + 1);
            result.addSuccess(student.getStdinstid() + " -> " + target.getSecname());
        }
        return result;
    }

    // ------------------------------------------------------------------ helpers

    private static int blockEnd(int sectionIndex, int base, int extra) {
        return (sectionIndex + 1) * base + Math.min(sectionIndex + 1, extra);
    }

    private void applySection(Students student, Long secid, Long adminId) {
        student.setStdsecid(secid);
        student.setStdlastupdatedby(adminId != null ? adminId : 0L);
        student.setStdlastupdatedat(LocalDateTime.now());
        studentsRepository.save(student);
    }

    private Batches requireBatch(Long bchid) {
        return batchesRepository.findById(bchid)
                .orElseThrow(() -> new IllegalArgumentException("Batch not found: " + bchid));
    }

    private BatchSections requireSection(Long bchid, Long secid) {
        BatchSections section = sectionsRepository.findById(secid)
                .orElseThrow(() -> new IllegalArgumentException("Section not found."));
        if (!bchid.equals(section.getSecbchid()) || section.getSecrowstate() == null || section.getSecrowstate() <= 0) {
            throw new IllegalArgumentException("Section does not belong to this batch.");
        }
        return section;
    }

    private String normaliseName(String rawName) {
        String name = rawName == null ? "" : rawName.trim().toUpperCase(Locale.ROOT);
        if (!SECTION_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Section name must be 1-10 letters or digits (for example A, B, C).");
        }
        return name;
    }

    private void validateCapacity(Integer capacity) {
        if (capacity != null && capacity <= 0) {
            throw new IllegalArgumentException("Section capacity must be a positive number (or left empty).");
        }
    }

    private String capacityWarning(Batches batch) {
        long total = 0;
        for (BatchSections s : getActiveSections(batch.getBchid())) {
            total += s.getSeccapacity() == null ? 0 : s.getSeccapacity();
        }
        if (batch.getBchcapacity() != null && total > batch.getBchcapacity()) {
            return "Section capacities add up to " + total + ", more than the batch intake of " + batch.getBchcapacity() + ".";
        }
        return null;
    }

    private StudentImportResult fail(StudentImportResult result, String message) {
        result.addError(message);
        result.setErrorCount(result.getErrorCount() + 1);
        return result;
    }

    private void rowError(StudentImportResult result, String message) {
        result.addError(message);
        result.setErrorCount(result.getErrorCount() + 1);
    }

    private String column(CSVRecord record, String... names) {
        for (String name : names) {
            if (record.isMapped(name)) {
                String value = record.get(name);
                if (value != null) {
                    return value;
                }
            }
        }
        return null;
    }
}
