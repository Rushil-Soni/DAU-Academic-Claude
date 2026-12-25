package com.ecampus.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

/**
 * Links an offering ({@code termcourses} row) to a section of a batch. An offering with no rows here
 * is "generic" and serves every student. {@code tcscrsid} and {@code tcstrmid} are copies of the
 * offering's course and term, kept consistent by a composite foreign key in the database.
 */
@Entity
@Table(name = "termcoursesections", schema = "ec2")
public class TermCourseSections {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "termcoursesections_gen")
    @SequenceGenerator(name = "termcoursesections_gen", sequenceName = "ec2.termcoursesections_seq", allocationSize = 1)
    @Column(name = "tcsid")
    private Long tcsid;

    @Column(name = "tcstcrid", nullable = false)
    private Long tcstcrid;

    @Column(name = "tcssecid", nullable = false)
    private Long tcssecid;

    @Column(name = "tcscrsid", nullable = false)
    private Long tcscrsid;

    @Column(name = "tcstrmid", nullable = false)
    private Long tcstrmid;

    public Long getTcsid() { return tcsid; }
    public void setTcsid(Long tcsid) { this.tcsid = tcsid; }
    public Long getTcstcrid() { return tcstcrid; }
    public void setTcstcrid(Long tcstcrid) { this.tcstcrid = tcstcrid; }
    public Long getTcssecid() { return tcssecid; }
    public void setTcssecid(Long tcssecid) { this.tcssecid = tcssecid; }
    public Long getTcscrsid() { return tcscrsid; }
    public void setTcscrsid(Long tcscrsid) { this.tcscrsid = tcscrsid; }
    public Long getTcstrmid() { return tcstrmid; }
    public void setTcstrmid(Long tcstrmid) { this.tcstrmid = tcstrmid; }
}
