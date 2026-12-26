package com.ecampus.dto.master;

/** One row of the section summary shown on the batch detail page. */
public class SectionSummaryDTO {

    private final Long secid;
    private final String secname;
    private final Integer seccapacity;
    private final long studentCount;
    private final long offeringCount;

    public SectionSummaryDTO(Long secid, String secname, Integer seccapacity, long studentCount, long offeringCount) {
        this.secid = secid;
        this.secname = secname;
        this.seccapacity = seccapacity;
        this.studentCount = studentCount;
        this.offeringCount = offeringCount;
    }

    public Long getSecid() { return secid; }
    public String getSecname() { return secname; }
    public Integer getSeccapacity() { return seccapacity; }
    public long getStudentCount() { return studentCount; }
    public long getOfferingCount() { return offeringCount; }
}
