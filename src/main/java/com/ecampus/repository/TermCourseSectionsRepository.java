package com.ecampus.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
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
}
