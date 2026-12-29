package com.ecampus.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class GradeModSummaryDTO {
    private Long id;
    private String courseCode;
    private String courseName;
    private String fullCourseInfo;
    private String approverRemarks; // Dean/Registrar feedback
    private String status;
    private LocalDateTime date;
    private Integer tcrId;          // offering of the request (used to attach the section label)
    private String offeringSuffix;  // " - Section 2023: A" etc.; empty for generic offerings

    public GradeModSummaryDTO(Long id, String courseCode, String courseName, String fullCourseInfo,
            String approverRemarks, String status, LocalDateTime date, Integer tcrId) {
        this.id = id; this.courseCode = courseCode; this.courseName = courseName;
        this.fullCourseInfo = fullCourseInfo; this.approverRemarks = approverRemarks;
        this.status = status; this.date = date; this.tcrId = tcrId;
    }
    
    // A helper method to dsiplay  {"Course Code" - "Course Name"}
    public String getCourseInfo() {
        return courseCode + " - " + courseName + (offeringSuffix == null ? "" : offeringSuffix);
    }
}

