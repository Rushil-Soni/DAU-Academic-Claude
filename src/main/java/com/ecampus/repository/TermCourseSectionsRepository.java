package com.ecampus.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.ecampus.model.TermCourseSections;

@Repository
public interface TermCourseSectionsRepository extends JpaRepository<TermCourseSections, Long> {

    List<TermCourseSections> findByTcstcrid(Long tcstcrid);

    List<TermCourseSections> findByTcssecid(Long tcssecid);

    void deleteByTcstcrid(Long tcstcrid);

    List<TermCourseSections> findByTcstrmid(Long tcstrmid);

    /** Batches that have this course in one of their semesters of the given term. */
    @Query(value = """
        SELECT DISTINCT s.strbchid
        FROM ec2.semesters s
        JOIN ec2.semestercourses sc ON sc.scrstrid = s.strid
        WHERE s.strtrmid = :trmid AND sc.scrcrsid = :crsid
          AND s.strrowstate > 0 AND sc.scrrowstate > 0
        """, nativeQuery = true)
    List<Long> findBatchIdsTakingCourse(@Param("crsid") Long crsid, @Param("trmid") Long trmid);

    /** Registrations / grades / references: an offering with any of these must not be deleted or re-sectioned. */
    @Query(value = "SELECT COUNT(*) FROM ec2.studentregistrationcourses WHERE srctcrid = :tcrid", nativeQuery = true)
    long countRegistrations(@Param("tcrid") Long tcrid);

    @Query(value = "SELECT COUNT(*) FROM ec2.egcrstt1 WHERE tcrid = :tcrid", nativeQuery = true)
    long countGradeRows(@Param("tcrid") Long tcrid);

    @Query(value = "SELECT COUNT(*) FROM ec2.termcourseavailablefor WHERE tcatcrid = :tcrid", nativeQuery = true)
    long countAvailableFor(@Param("tcrid") Long tcrid);

    @Query(value = "SELECT COUNT(*) FROM ec2.semestercourses WHERE scrtcrid = :tcrid", nativeQuery = true)
    long countSemesterCoursePointers(@Param("tcrid") Long tcrid);

    // ---- termcoursecredits (a plain table: nothing creates its rows automatically) ----

    /** Copies the credit row of one offering to another. Returns the number of rows inserted (0 = source has none). */
    @Modifying
    @Query(value = """
        INSERT INTO ec2.termcoursecredits
          (tccid, tcctcrid, tcclectures, tcctutorials, tccpracticals, tcccreditpoints, tccmarks,
           tcccreatedby, tcccreatedat, tccrowstate)
        SELECT (SELECT COALESCE(MAX(x.tccid), 0) + 1 FROM ec2.termcoursecredits x), :dst,
               s.tcclectures, s.tcctutorials, s.tccpracticals, s.tcccreditpoints, s.tccmarks,
               :adminId, CURRENT_TIMESTAMP, 1
        FROM ec2.termcoursecredits s
        WHERE s.tcctcrid = :src AND s.tccrowstate > 0
        ORDER BY s.tccid
        LIMIT 1
        """, nativeQuery = true)
    int copyCredits(@Param("src") Long src, @Param("dst") Long dst, @Param("adminId") Long adminId);

    /** Fallback when the source offering has no credit row: build it from the course catalogue entry. */
    @Modifying
    @Query(value = """
        INSERT INTO ec2.termcoursecredits
          (tccid, tcctcrid, tcclectures, tcctutorials, tccpracticals, tcccreditpoints, tccmarks,
           tcccreatedby, tcccreatedat, tccrowstate)
        SELECT (SELECT COALESCE(MAX(x.tccid), 0) + 1 FROM ec2.termcoursecredits x), :dst,
               c.crslectures, c.crstutorials, c.crspracticals, c.crscreditpoints, :marks,
               :adminId, CURRENT_TIMESTAMP, 1
        FROM ec2.courses c
        WHERE c.crsid = :crsid
        """, nativeQuery = true)
    int insertCreditsFromCourse(@Param("dst") Long dst, @Param("crsid") Long crsid,
                                @Param("marks") Long marks, @Param("adminId") Long adminId);

    @Modifying
    @Query(value = "DELETE FROM ec2.termcoursecredits WHERE tcctcrid = :tcrid", nativeQuery = true)
    int deleteCredits(@Param("tcrid") Long tcrid);

    /**
     * One row per offering: {tcrid, "2023: A, B; 2024: C"}. Aggregated in SQL, so an offering linked to several
     * sections can never produce duplicate rows when its label is attached to a list.
     */
    @Query(value = """
        SELECT q.tcstcrid, STRING_AGG(q.lbl, '; ' ORDER BY q.bchname)
        FROM (
            SELECT x.tcstcrid, b.bchname,
                   b.bchname || ': ' || STRING_AGG(s.secname, ', ' ORDER BY s.secname) AS lbl
            FROM ec2.termcoursesections x
            JOIN ec2.batchsections s ON s.secid = x.tcssecid
            JOIN ec2.batches b ON b.bchid = s.secbchid
            WHERE x.tcstcrid IN (:tcrids)
            GROUP BY x.tcstcrid, b.bchname
        ) q
        GROUP BY q.tcstcrid
        """, nativeQuery = true)
    List<Object[]> findSectionLabels(@Param("tcrids") java.util.Collection<Long> tcrids);

    /** Of the given offerings, those whose course has more than one ACTIVE offering in the same term. */
    @Query(value = """
        SELECT tc.tcrid FROM ec2.termcourses tc
        WHERE tc.tcrid IN (:tcrids)
          AND (SELECT COUNT(*) FROM ec2.termcourses t2
                WHERE t2.tcrcrsid = tc.tcrcrsid AND t2.tcrtrmid = tc.tcrtrmid AND t2.tcrrowstate > 0) > 1
        """, nativeQuery = true)
    List<Long> findTcridsWithSiblingOfferings(@Param("tcrids") java.util.Collection<Long> tcrids);
}
