package com.ecampus.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.ecampus.model.BatchSections;

@Repository
public interface BatchSectionsRepository extends JpaRepository<BatchSections, Long> {

    List<BatchSections> findBySecbchidAndSecrowstateGreaterThanOrderBySecname(Long secbchid, Long rowstate);

    long countBySecbchidAndSecrowstateGreaterThan(Long secbchid, Long rowstate);

    boolean existsBySecbchidAndSecname(Long secbchid, String secname);

    /** Includes soft-deleted sections (the name is unique per batch in the database). */
    Optional<BatchSections> findBySecbchidAndSecname(Long secbchid, String secname);

    /** Active students currently in the section. */
    @Query(value = "SELECT COUNT(*) FROM ec2.students s WHERE s.stdsecid = :secid AND s.stdrowstate > 0", nativeQuery = true)
    long countStudents(@Param("secid") Long secid);

    /** Offerings linked to the section. */
    @Query(value = "SELECT COUNT(*) FROM ec2.termcoursesections t WHERE t.tcssecid = :secid", nativeQuery = true)
    long countOfferings(@Param("secid") Long secid);
}
