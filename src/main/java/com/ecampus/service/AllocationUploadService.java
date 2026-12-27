package com.ecampus.service;

import java.io.ByteArrayInputStream;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.ecampus.model.StudentRegistrationCourses;
import com.ecampus.model.StudentRegistrations;
import com.ecampus.repository.SemestersRepository;
import com.ecampus.repository.StudentRegistrationCoursesRepository;
import com.ecampus.repository.StudentRegistrationsRepository;
import com.ecampus.repository.StudentsRepository;
import com.ecampus.repository.TermsRepository;

/**
 * Admin allocation uploads (elective registration result, add/drop result).
 *
 * Normal run: the whole file is ONE transaction; any bad row rolls everything back, every bad row is reported,
 * and the file + error list are stored in ec2.pendinguploads so the admin can come back later (even after closing the browser).
 * Forced run (admin override, only possible for a stored FAILED upload): every row is its own transaction; good rows are
 * saved, bad rows are skipped and listed. A forced run can never be repeated.
 */
@Service
public class AllocationUploadService {

    public static final String ELECTIVE_REG = "ELECTIVE_REG";
    public static final String ADD_DROP = "ADD_DROP";

    public static class Upload {
        private Long id; private String type; private String fileName; private String status;
        private List<String> errors = new ArrayList<>(); private Integer appliedRows; private Integer skippedRows;
        private boolean forced; private LocalDateTime createdAt;
        public Long getId() { return id; }
        public String getType() { return type; }
        public String getFileName() { return fileName; }
        public String getStatus() { return status; }
        public List<String> getErrors() { return errors; }
        public Integer getAppliedRows() { return appliedRows; }
        public Integer getSkippedRows() { return skippedRows; }
        public boolean isForced() { return forced; }
        public LocalDateTime getCreatedAt() { return createdAt; }
        public boolean isFailed() { return "FAILED".equals(status); }
        public boolean isInterrupted() { return "PROCESSING".equals(status); }
    }

    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager txManager;
    @Autowired private StudentsRepository studRepo;
    @Autowired private TermsRepository termRepo;
    @Autowired private SemestersRepository semRepo;
    @Autowired private StudentRegistrationsRepository stdRegRepo;
    @Autowired private StudentRegistrationCoursesRepository studRegCrsRepo;
    @Autowired private ElectiveAllocationHelper allocHelper;

    // ------------------------------------------------------------------ public API

    /** Unresolved (FAILED or interrupted) upload of this type, if any. */
    public Upload findOpen(String type) {
        return findOne("SELECT pupid, puptype, pupfilename, pupstatus, puperrors, pupappliedrows, pupskippedrows, pupforced, pupcreatedat "
                + "FROM ec2.pendinguploads WHERE puptype = ? AND pupstatus IN ('PROCESSING','FAILED') ORDER BY pupid DESC LIMIT 1", type);
    }

    /** Most recent finished upload of this type (to show what a forced run skipped). */
    public Upload findLastDone(String type) {
        return findOne("SELECT pupid, puptype, pupfilename, pupstatus, puperrors, pupappliedrows, pupskippedrows, pupforced, pupcreatedat "
                + "FROM ec2.pendinguploads WHERE puptype = ? AND pupstatus = 'DONE' ORDER BY pupid DESC LIMIT 1", type);
    }

    /** Stores the file, then runs it in normal (all-or-nothing) mode. */
    public Upload submit(String type, String fileName, byte[] data, Long userId) {
        if (findOpen(type) != null) {
            throw new IllegalStateException("There is an unresolved upload. Force it or discard it first.");
        }
        Long id = jdbc.queryForObject("SELECT nextval('ec2.pendinguploads_seq')", Long.class);
        jdbc.update("INSERT INTO ec2.pendinguploads (pupid, puptype, pupfilename, pupdata, pupstatus, pupcreatedby, pupcreatedat) "
                + "VALUES (?,?,?,?, 'PROCESSING', ?, now())", id, type, fileName, data, userId);
        return run(id, false);
    }

    /** Admin override: only for an upload that is stored as FAILED or was interrupted. */
    public Upload force(Long id) {
        Upload u = findOpen(typeOf(id));
        if (u == null || !u.getId().equals(id)) {
            throw new IllegalStateException("This upload is no longer open.");
        }
        return run(id, true);
    }

    public void discard(Long id) {
        jdbc.update("UPDATE ec2.pendinguploads SET pupstatus='DISCARDED', pupupdatedat=now() WHERE pupid=? AND pupstatus IN ('PROCESSING','FAILED')", id);
    }

    // ------------------------------------------------------------------ run

    private Upload run(Long id, boolean force) {
        String type = typeOf(id);
        byte[] data = jdbc.queryForObject("SELECT pupdata FROM ec2.pendinguploads WHERE pupid=?", byte[].class, id);
        jdbc.update("UPDATE ec2.pendinguploads SET pupstatus='PROCESSING', pupupdatedat=now() WHERE pupid=?", id);

        List<String> errors = new ArrayList<>();
        int applied = 0;
        try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(data))) {
            Sheet sheet = wb.getSheetAt(0);
            DataFormatter fmt = new DataFormatter();
            List<String[]> rows = new ArrayList<>();
            List<Integer> rowNums = new ArrayList<>();
            for (Row row : sheet) {
                if (row.getRowNum() == 0) continue; // header
                String[] cells = new String[6];
                boolean blank = true;
                for (int c = 0; c < cells.length; c++) {
                    Cell cell = row.getCell(c);
                    cells[c] = cell == null ? "" : fmt.formatCellValue(cell).trim();
                    if (!cells[c].isEmpty()) blank = false;
                }
                if (!blank) { rows.add(cells); rowNums.add(row.getRowNum() + 1); }
            }

            TransactionTemplate tt = new TransactionTemplate(txManager);
            if (!force) {
                int[] ok = {0};
                tt.execute(status -> {
                    for (int i = 0; i < rows.size(); i++) {
                        try { apply(type, rows.get(i), rowNums.get(i)); ok[0]++; }
                        catch (Exception e) { errors.add("Row " + rowNums.get(i) + ": " + message(e)); }
                    }
                    if (!errors.isEmpty()) status.setRollbackOnly();
                    return null;
                });
                applied = errors.isEmpty() ? ok[0] : 0;
            } else {
                for (int i = 0; i < rows.size(); i++) {
                    final int idx = i;
                    try { tt.execute(status -> { apply(type, rows.get(idx), rowNums.get(idx)); return null; }); applied++; }
                    catch (Exception e) { errors.add("Row " + rowNums.get(idx) + ": " + message(e) + " (skipped)"); }
                }
            }
        } catch (Exception e) {
            errors.add("File could not be read: " + message(e));
            applied = 0;
        }

        boolean failed = !errors.isEmpty() && !force;
        jdbc.update("UPDATE ec2.pendinguploads SET pupstatus=?, puperrors=?, pupappliedrows=?, pupskippedrows=?, pupforced=?, pupupdatedat=now() WHERE pupid=?",
                failed ? "FAILED" : "DONE", errors.isEmpty() ? null : String.join("\n", errors), applied, errors.size(), force, id);
        return findById(id);
    }

    private String typeOf(Long id) {
        return jdbc.queryForObject("SELECT puptype FROM ec2.pendinguploads WHERE pupid=?", String.class, id);
    }

    private String message(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage().replaceFirst("^Row \\d+: ", "");
    }

    // ------------------------------------------------------------------ row logic (moved unchanged from the controllers, plus explicit checks)

    private void apply(String type, String[] c, int excelRow) {
        String stdinstid = c[0];
        Long stdid = studRepo.findStdid(stdinstid);
        if (stdid == null) throw new IllegalStateException("student " + stdinstid + " not found");
        Long bchid = studRepo.findBatchIdByStudentId(stdinstid);
        Long trmid = termRepo.findMaxTrmid();
        Long strid = semRepo.findSemByBchAndTrm(bchid, trmid);
        StudentRegistrations stdReg = stdRegRepo.findByStudentIdAndSemesterId(stdid, strid);
        if (stdReg == null) throw new IllegalStateException("student " + stdinstid + " has no registration for the current semester");

        if (ELECTIVE_REG.equals(type)) {
            addCourse(stdid, bchid, trmid, stdReg, c[4], excelRow);
        } else {
            if (!c[1].isEmpty()) {
                Object[] v = allocHelper.pickOffering(stdid, bchid, trmid, c[1], excelRow);
                Long tcrid = ((Number) v[0]).longValue();
                StudentRegistrationCourses src = studRegCrsRepo.findBySrgidTcrid(stdReg.getSrgid(), tcrid);
                if (src == null) throw new IllegalStateException("student " + stdinstid + " is not registered in dropped course " + c[1]);
                allocHelper.release(tcrid, bchid, excelRow);
                src.setSrcstatus("DROPPED");
                studRegCrsRepo.save(src);
            }
            if (!c[2].isEmpty()) {
                addCourse(stdid, bchid, trmid, stdReg, c[2], excelRow);
            }
        }
    }

    private void addCourse(Long stdid, Long bchid, Long trmid, StudentRegistrations stdReg, String crscode, int excelRow) {
        if (crscode.isEmpty()) throw new IllegalStateException("course code is empty");
        Object[] v = allocHelper.pickOffering(stdid, bchid, trmid, crscode, excelRow);
        Long tcrid = ((Number) v[0]).longValue();
        Long ctpid = v[1] == null ? null : ((Number) v[1]).longValue();
        allocHelper.book(tcrid, bchid, excelRow);

        StudentRegistrationCourses src = new StudentRegistrationCourses();
        src.setSrcid(studRegCrsRepo.findMaxSrcId() + 1);
        src.setSrcsrgid(stdReg.getSrgid());
        src.setSrctcrid(tcrid);
        src.setSrctype("REGULARADD");
        src.setSrcscrid(null);
        src.setSrcstatus("ACTIVE");
        src.setSrccreatedat(LocalDateTime.now());
        src.setSrccreatedby(3809L);   // unchanged from the original code (documented in POST_IMPLEMENTATION_NOTES)
        src.setSrcrowstate(1L);
        src.setOrigCtpid(ctpid);
        src.setCurrCtpid(ctpid);
        studRegCrsRepo.save(src);
    }

    // ------------------------------------------------------------------ jdbc helpers

    private Upload findById(Long id) {
        return findOne("SELECT pupid, puptype, pupfilename, pupstatus, puperrors, pupappliedrows, pupskippedrows, pupforced, pupcreatedat "
                + "FROM ec2.pendinguploads WHERE pupid = ?", id);
    }

    private Upload findOne(String sql, Object arg) {
        List<Upload> list = jdbc.query(sql, (rs, n) -> {
            Upload u = new Upload();
            u.id = rs.getLong(1); u.type = rs.getString(2); u.fileName = rs.getString(3); u.status = rs.getString(4);
            String err = rs.getString(5);
            if (err != null && !err.isBlank()) u.errors = List.of(err.split("\n"));
            u.appliedRows = (Integer) rs.getObject(6); u.skippedRows = (Integer) rs.getObject(7);
            u.forced = rs.getBoolean(8);
            java.sql.Timestamp ts = rs.getTimestamp(9);
            u.createdAt = ts == null ? null : ts.toLocalDateTime();
            return u;
        }, arg);
        return list.isEmpty() ? null : list.get(0);
    }
}
