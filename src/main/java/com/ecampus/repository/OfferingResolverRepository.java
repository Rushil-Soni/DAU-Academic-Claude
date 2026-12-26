package com.ecampus.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.ecampus.model.TermCourses;

/**
 * Active term course lookup for {@link com.ecampus.service.OfferingResolver}. Both queries return the offerings
 * of one course in one term that a student may take, best match first ({@code linked} = 1 when the
 * offering is explicitly linked to the student's section, 0 when it is a generic offering).
 */
@Repository
public interface OfferingResolverRepository extends JpaRepository<TermCourses, Long> {

    interface ActiveTermCourse {
        Long getTcrid();
        Integer getLinked();
    }

    /** Student WITH a section: offerings linked to it, else generic ones if its section has none for this course/term. */
    @Query(value = """
        SELECT tc.tcrid AS tcrid, 1 AS linked
        FROM ec2.termcourses tc
        WHERE tc.tcrcrsid = :crsid AND tc.tcrtrmid = :trmid AND tc.tcrrowstate > 0
          AND EXISTS (SELECT 1 FROM ec2.termcoursesections x
                       WHERE x.tcstcrid = tc.tcrid AND x.tcssecid = :secid)
        UNION ALL
        SELECT tc.tcrid AS tcrid, 0 AS linked
        FROM ec2.termcourses tc
        WHERE tc.tcrcrsid = :crsid AND tc.tcrtrmid = :trmid AND tc.tcrrowstate > 0
          AND NOT EXISTS (SELECT 1 FROM ec2.termcoursesections x WHERE x.tcstcrid = tc.tcrid)
          AND NOT EXISTS (SELECT 1 FROM ec2.termcoursesections y
                            JOIN ec2.termcourses t2 ON t2.tcrid = y.tcstcrid
                           WHERE y.tcssecid = :secid AND y.tcscrsid = :crsid AND y.tcstrmid = :trmid
                             AND t2.tcrrowstate > 0)  -- a soft-deleted section offering must not block the generic fallback
        ORDER BY linked DESC, tcrid
        """, nativeQuery = true)
    List<ActiveTermCourse> findActiveTermCoursesForSection(@Param("crsid") Long crsid,
                                                     @Param("trmid") Long trmid,
                                                     @Param("secid") Long secid);

    /** Student WITHOUT a section: generic offerings only. */
    @Query(value = """
        SELECT tc.tcrid AS tcrid, 0 AS linked
        FROM ec2.termcourses tc
        WHERE tc.tcrcrsid = :crsid AND tc.tcrtrmid = :trmid AND tc.tcrrowstate > 0
          AND NOT EXISTS (SELECT 1 FROM ec2.termcoursesections x WHERE x.tcstcrid = tc.tcrid)
        ORDER BY tc.tcrid
        """, nativeQuery = true)
    List<ActiveTermCourse> findGenericActiveTermCourses(@Param("crsid") Long crsid,
                                                  @Param("trmid") Long trmid);

    /**
     * Retake pool: EVERY active offering of the course in the term, whatever batch/section it serves.
     * Used for backlog / grade-improvement / audit registrations, where the student may sit in a
     * different batch than the one the offering was created for.
     */
    @Query(value = """
        SELECT tc.tcrid AS tcrid, 0 AS linked
        FROM ec2.termcourses tc
        WHERE tc.tcrcrsid = :crsid AND tc.tcrtrmid = :trmid AND tc.tcrrowstate > 0
        ORDER BY tc.tcrid
        """, nativeQuery = true)
    List<ActiveTermCourse> findAllActiveTermCourses(@Param("crsid") Long crsid,
                                                    @Param("trmid") Long trmid);
}
