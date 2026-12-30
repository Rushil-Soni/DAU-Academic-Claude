package com.ecampus.model;

import jakarta.persistence.*;

/**
 * One row per (term course, section) in ec2.termcourses_sections.
 * Section 'X' means a single, non-sectioned offering; 'A', 'B', ... are real sections.
 * tcrfacultyid is nullable and has no FK (termcourses uses 0/NULL for "unassigned").
 */
@Entity
@Table(name = "termcourses_sections", schema = "ec2")
public class TermCourseSections {

    public static final String NO_SECTION = "X";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "tcsid")
    private Long tcsid;

    @Column(name = "tcrid", nullable = false)
    private Long tcrid;

    @Column(name = "section", nullable = false, length = 2)
    private String section;

    @Column(name = "slot")
    private Long slot;

    @Column(name = "tcrfacultyid")
    private Long tcrfacultyid;

    @Column(name = "room_no", length = 10)
    private String roomNo;

    public Long getTcsid() { return tcsid; }
    public void setTcsid(Long tcsid) { this.tcsid = tcsid; }
    public Long getTcrid() { return tcrid; }
    public void setTcrid(Long tcrid) { this.tcrid = tcrid; }
    public String getSection() { return section; }
    public void setSection(String section) { this.section = section; }
    public Long getSlot() { return slot; }
    public void setSlot(Long slot) { this.slot = slot; }
    public Long getTcrfacultyid() { return tcrfacultyid; }
    public void setTcrfacultyid(Long tcrfacultyid) { this.tcrfacultyid = tcrfacultyid; }
    public String getRoomNo() { return roomNo; }
    public void setRoomNo(String roomNo) { this.roomNo = roomNo; }
}
