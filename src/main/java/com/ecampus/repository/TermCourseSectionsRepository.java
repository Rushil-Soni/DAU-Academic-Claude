package com.ecampus.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.ecampus.model.TermCourseSections;

@Repository
public interface TermCourseSectionsRepository extends JpaRepository<TermCourseSections, Long> {

    List<TermCourseSections> findByTcstcrid(Long tcstcrid);

    List<TermCourseSections> findByTcssecid(Long tcssecid);

    void deleteByTcstcrid(Long tcstcrid);
}
