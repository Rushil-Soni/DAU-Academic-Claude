package com.ecampus.repository;

/**
 * Shared SQL fragments for section-aware lookups (Phase 6).
 *
 * VISIBLE_TO_SECTION: offering {@code tc} (alias of ec2.termcourses) may be taken by a student whose section is
 * {@code :secid} (null = no section). Mirrors OfferingResolver rules 2 and 3, including the override rule:
 * a generic offering is hidden when an ACTIVE offering of the same course and term is linked to the student's
 * section. Bind {@code :sectionsOn} to {@code sections.enabled}; when false the fragment is always true
 * (legacy behaviour). Always bind both parameters via CAST-friendly types (Long / Boolean).
 */
public final class SectionSql {
    private SectionSql() {}

    public static final String VISIBLE_TO_SECTION =
        " AND (CAST(:sectionsOn AS boolean) = false" +
        "  OR EXISTS (SELECT 1 FROM ec2.termcoursesections ts1 WHERE ts1.tcstcrid = tc.tcrid AND ts1.tcssecid = CAST(:secid AS bigint))" +
        "  OR (NOT EXISTS (SELECT 1 FROM ec2.termcoursesections ts2 WHERE ts2.tcstcrid = tc.tcrid)" +
        "      AND NOT EXISTS (SELECT 1 FROM ec2.termcoursesections ts3" +
        "                        JOIN ec2.termcourses t3 ON t3.tcrid = ts3.tcstcrid" +
        "                       WHERE ts3.tcssecid = CAST(:secid AS bigint) AND ts3.tcscrsid = tc.tcrcrsid" +
        "                         AND ts3.tcstrmid = tc.tcrtrmid AND t3.tcrrowstate > 0))) ";
}
