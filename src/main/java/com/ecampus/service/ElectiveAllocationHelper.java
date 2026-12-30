package com.ecampus.service;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.ecampus.repository.TermCourseAvailableForRepository;
import com.ecampus.repository.TermCoursesRepository;

/**
 * Used by the admin allocation uploads (elective registration, add/drop). Electives are section-less: an
 * offering is open to a batch through a row with section 'X'. Fails loudly when the course code matches
 * several offerings, and checks that seat counters change exactly one (offering, batch) row.
 */
@Component
public class ElectiveAllocationHelper {

    @Autowired
    private TermCoursesRepository termCoursesRepo;

    @Autowired
    private TermCourseAvailableForRepository availableForRepo;

    /** @return {tcrid, ctpid} of the single offering of {@code crscode} that this batch may be allocated. */
    public Object[] pickOffering(Long stdid, Long bchid, Long trmid, String crscode, int excelRow) {
        List<Object[]> rows = termCoursesRepo.findForElectiveRegSave(bchid, trmid, crscode);
        if (rows.isEmpty()) {
            throw new IllegalStateException("Row " + excelRow + ": course " + crscode + " is not open for this student's batch in this term.");
        }
        List<Long> tcrids = rows.stream().map(r -> ((Number) r[0]).longValue()).distinct().collect(Collectors.toList());
        if (tcrids.size() > 1) {
            throw new IllegalStateException("Row " + excelRow + ": course " + crscode + " matches " + tcrids.size()
                    + " offerings for this batch (" + tcrids + "). Fix the offerings; nothing was guessed.");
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
