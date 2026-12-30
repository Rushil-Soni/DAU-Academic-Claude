package com.ecampus.repository;

import com.ecampus.model.TermCourseSections;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface TermCourseSectionsRepository extends JpaRepository<TermCourseSections, Long> {

    List<TermCourseSections> findByTcridOrderBySection(Long tcrid);

    Optional<TermCourseSections> findByTcridAndSection(Long tcrid, String section);

    boolean existsByTcrid(Long tcrid);

    /** Section rows of one faculty member for one offering. */
    List<TermCourseSections> findByTcridAndTcrfacultyidOrderBySection(Long tcrid, Long tcrfacultyid);

    /** Offerings of a term in which the faculty teaches at least one section. */
    @Query("SELECT DISTINCT s.tcrid FROM TermCourseSections s, TermCourses t " +
            "WHERE s.tcrid = t.tcrid AND t.term.trmid = :trmid AND s.tcrfacultyid = :facultyId " +
            "AND t.tcrrowstate > 0")
    List<Long> findTcridsTaughtByFaculty(@Param("trmid") Long trmid, @Param("facultyId") Long facultyId);

    @Modifying
    @Query("DELETE FROM TermCourseSections s WHERE s.tcrid = :tcrid")
    void deleteAllByTcrid(@Param("tcrid") Long tcrid);
}
