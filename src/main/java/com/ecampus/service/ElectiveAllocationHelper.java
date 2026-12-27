package com.ecampus.service;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.ecampus.model.Students;
import com.ecampus.repository.StudentsRepository;
import com.ecampus.repository.TermCourseAvailableForRepository;
import com.ecampus.repository.TermCoursesRepository;

/**
 * Used by the admin allocation uploads (elective registration, add/drop). Replaces the old
 * {@code findForElectiveRegSave(...).get(0)} with a lookup that follows the student's section and fails
 * loudly when the course code still matches several offerings, and checks that seat counters change
 * exactly one (offering, batch) row.
 */
@Component
public class ElectiveAllocationHelper {

    @Autowired
    private TermCoursesRepository termCoursesRepo;

    @Autowired
    private TermCourseAvailableForRepository availableForRepo;

    @Autowired
    private StudentsRepository studentsRepo;

    @Autowired
    private OfferingResolver offeringResolver;

    /** @return {tcrid, ctpid} of the single offering of {@code crscode} that this student may be allocated. */
    public Object[] pickOffering(Long stdid, Long bchid, Long trmid, String crscode, int excelRow) {
        Students st = studentsRepo.findStudent(stdid);
        Long secid = st == null ? null : st.getStdsecid();
        List<Object[]> rows = termCoursesRepo.findForElectiveRegSave(bchid, trmid, crscode, secid, offeringResolver.isSectionsEnabled());
        if (rows.isEmpty()) {
            throw new IllegalStateException("Row " + excelRow + ": course " + crscode + " is not open for this student's batch in this term.");
        }
        if (rows.size() > 1) {
            throw new IllegalStateException("Row " + excelRow + ": course " + crscode + " matches " + rows.size()
                    + " offerings for this student (" + rows.stream().map(r -> String.valueOf(r[0])).toList()
                    + "). Fix the offerings or the section links; nothing was guessed.");
        }
        return rows.get(0);
    }

    /** Seats are tracked per (offering, batch): only that one row may change. */
    public void book(Long tcrid, Long bchid, int excelRow) {
        requireOne(availableForRepo.incrementBookedCount(tcrid, bchid), tcrid, bchid, excelRow);
    }

    public void release(Long tcrid, Long bchid, int excelRow) {
        requireOne(availableForRepo.decrementBookedCount(tcrid, bchid), tcrid, bchid, excelRow);
    }

    private void requireOne(int updated, Long tcrid, Long bchid, int excelRow) {
        if (updated != 1) {
            throw new IllegalStateException("Row " + excelRow + ": expected exactly one seat record for offering " + tcrid
                    + " and batch " + bchid + " but found " + updated + ".");
        }
    }
}
