package com.ecampus.service;

import com.ecampus.model.Students;
import com.ecampus.repository.StudentsRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Assigns the two section letters of students (students.section_institute / section_program).
 * Letters are 1-2 characters A-Z, uppercased. 'X' is reserved (means "no section") and is never stored here.
 * There is no master list of sections: the letters in use come from the students themselves.
 */
@Service
public class StudentSectionService {

    private static final Pattern LETTER = Pattern.compile("^[A-Z]{1,2}$");

    public enum Kind { INSTITUTE, PROGRAM }

    /** Result of a bulk operation: how many rows changed and one line per problem. */
    public static class Result {
        public int changed;
        public int unchanged;
        public final List<String> errors = new ArrayList<>();
        public String summary() {
            return changed + " updated, " + unchanged + " unchanged, " + errors.size() + " problem(s).";
        }
    }

    @Autowired
    private StudentsRepository studentsRepository;

    /** Normalises a letter. Blank -> null (clear). Throws for 'X' or anything that is not 1-2 letters A-Z. */
    public static String normalize(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        String v = raw.trim().toUpperCase();
        if ("X".equals(v)) {
            throw new IllegalArgumentException("'X' is reserved and cannot be assigned to a student.");
        }
        if (!LETTER.matcher(v).matches()) {
            throw new IllegalArgumentException("Section '" + raw.trim() + "' is invalid (use 1-2 letters A-Z).");
        }
        return v;
    }

    public static String get(Students s, Kind k) {
        return k == Kind.INSTITUTE ? s.getSectionInstitute() : s.getSectionProgram();
    }

    private static void set(Students s, Kind k, String v) {
        if (k == Kind.INSTITUTE) {
            s.setSectionInstitute(v);
        } else {
            s.setSectionProgram(v);
        }
    }

    /** Count of students per letter ("-" = unassigned) for a batch. */
    public Map<String, Long> summary(Long bchid, Kind kind) {
        Map<String, Long> out = new TreeMap<>();
        for (Students s : studentsRepository.findActiveStudentsByBatchId(bchid)) {
            String v = get(s, kind);
            out.merge(v == null ? "-" : v, 1L, Long::sum);
        }
        return out;
    }

    /**
     * Manual edit from the batch roster. Parallel lists (one entry per posted student); blank clears a letter.
     * Changing a letter that already has a value needs confirmChange.
     */
    @Transactional
    public Result assign(Long bchid, List<Long> stdids, List<String> institute, List<String> program, boolean confirmChange) {
        Result r = new Result();
        Map<Long, Students> inBatch = new HashMap<>();
        for (Students s : studentsRepository.findActiveStudentsByBatchId(bchid)) {
            inBatch.put(s.getStdid(), s);
        }
        List<Students> toSave = new ArrayList<>();
        boolean overwrite = false;
        for (int i = 0; stdids != null && i < stdids.size(); i++) {
            Students s = inBatch.get(stdids.get(i));
            if (s == null) {
                r.errors.add("Student id " + stdids.get(i) + " is not in this batch; skipped.");
                continue;
            }
            try {
                String ni = normalize(i < institute.size() ? institute.get(i) : null);
                String np = normalize(i < program.size() ? program.get(i) : null);
                boolean change = false;
                if (!Objects.equals(ni, s.getSectionInstitute())) {
                    overwrite |= s.getSectionInstitute() != null;
                    s.setSectionInstitute(ni);
                    change = true;
                }
                if (!Objects.equals(np, s.getSectionProgram())) {
                    overwrite |= s.getSectionProgram() != null;
                    s.setSectionProgram(np);
                    change = true;
                }
                if (change) {
                    toSave.add(s);
                } else {
                    r.unchanged++;
                }
            } catch (IllegalArgumentException ex) {
                r.errors.add(s.getStdinstid() + ": " + ex.getMessage());
            }
        }
        if (overwrite && !confirmChange) {
            throw new IllegalArgumentException(
                    "Some students already have a section and would be changed. Tick the confirmation box to proceed.");
        }
        studentsRepository.saveAll(toSave);
        r.changed = toSave.size();
        return r;
    }

    /**
     * CSV: header row with stdinstid plus section_institute and/or section_program.
     * A blank cell leaves the student unchanged; "-" clears the letter. Students of other batches are rejected.
     * Existing letters are overwritten only when overwrite is true.
     */
    @Transactional
    public Result importCsv(Long bchid, MultipartFile file, boolean overwrite) throws java.io.IOException {
        Result r = new Result();
        Map<String, Students> byInst = new HashMap<>();
        for (Students s : studentsRepository.findActiveStudentsByBatchId(bchid)) {
            byInst.put(s.getStdinstid(), s);
        }
        try (BufferedReader br = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String header = br.readLine();
            if (header == null) {
                r.errors.add("The file is empty.");
                return r;
            }
            List<String> cols = split(header.replace("\uFEFF", ""));
            int iId = indexOf(cols, "stdinstid");
            int iInst = indexOf(cols, "section_institute");
            int iProg = indexOf(cols, "section_program");
            if (iId < 0 || (iInst < 0 && iProg < 0)) {
                r.errors.add("Header must contain stdinstid and at least one of section_institute, section_program.");
                return r;
            }
            String line;
            int n = 1;
            List<Students> toSave = new ArrayList<>();
            while ((line = br.readLine()) != null) {
                n++;
                if (line.isBlank()) {
                    continue;
                }
                List<String> c = split(line);
                String id = cell(c, iId);
                Students s = byInst.get(id);
                if (s == null) {
                    r.errors.add("Line " + n + ": '" + id + "' is not an active student of this batch.");
                    continue;
                }
                try {
                    boolean change = apply(s, Kind.INSTITUTE, cell(c, iInst), iInst >= 0, overwrite, r, n);
                    change |= apply(s, Kind.PROGRAM, cell(c, iProg), iProg >= 0, overwrite, r, n);
                    if (change) {
                        toSave.add(s);
                    } else {
                        r.unchanged++;
                    }
                } catch (IllegalArgumentException ex) {
                    r.errors.add("Line " + n + " (" + id + "): " + ex.getMessage());
                }
            }
            studentsRepository.saveAll(toSave);
            r.changed = toSave.size();
        }
        return r;
    }

    private boolean apply(Students s, Kind k, String raw, boolean present, boolean overwrite, Result r, int line) {
        if (!present || raw.isEmpty()) {
            return false;
        }
        String nv = "-".equals(raw) ? null : normalize(raw);
        String cur = get(s, k);
        if (Objects.equals(cur, nv)) {
            return false;
        }
        if (cur != null && !overwrite) {
            r.errors.add("Line " + line + " (" + s.getStdinstid() + "): already in section " + cur
                    + " (" + k.name().toLowerCase() + "); not changed. Tick overwrite to change it.");
            return false;
        }
        set(s, k, nv);
        return true;
    }

    /**
     * Splits the students of a batch that have no letter yet into the given letters.
     * blocks=true: consecutive blocks in student-id order; false: round-robin. Existing letters are never touched.
     */
    @Transactional
    public Result autoSplit(Long bchid, Kind kind, List<String> letters, boolean blocks) {
        Result r = new Result();
        List<String> ls = new ArrayList<>();
        for (String l : letters) {
            String n = normalize(l);
            if (n != null && !ls.contains(n)) {
                ls.add(n);
            }
        }
        if (ls.isEmpty()) {
            throw new IllegalArgumentException("Give at least one section letter, e.g. A,B,C.");
        }
        List<Students> todo = new ArrayList<>();
        for (Students s : studentsRepository.findActiveStudentsByBatchId(bchid)) {
            if (get(s, kind) == null) {
                todo.add(s);
            } else {
                r.unchanged++;
            }
        }
        todo.sort(Comparator.comparing(Students::getStdinstid));
        int total = todo.size();
        int per = (int) Math.ceil(total / (double) ls.size());
        for (int i = 0; i < total; i++) {
            String letter = blocks ? ls.get(Math.min(i / Math.max(per, 1), ls.size() - 1)) : ls.get(i % ls.size());
            set(todo.get(i), kind, letter);
        }
        studentsRepository.saveAll(todo);
        r.changed = total;
        return r;
    }

    private static List<String> split(String line) {
        List<String> out = new ArrayList<>();
        for (String p : line.split(",", -1)) {
            out.add(p.trim().replaceAll("^\"|\"$", "").trim());
        }
        return out;
    }

    private static int indexOf(List<String> cols, String name) {
        for (int i = 0; i < cols.size(); i++) {
            if (cols.get(i).equalsIgnoreCase(name)) {
                return i;
            }
        }
        return -1;
    }

    private static String cell(List<String> c, int i) {
        return i >= 0 && i < c.size() ? c.get(i) : "";
    }
}
