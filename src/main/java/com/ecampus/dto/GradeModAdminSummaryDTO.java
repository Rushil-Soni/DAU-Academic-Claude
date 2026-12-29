package com.ecampus.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class GradeModAdminSummaryDTO {
    private Long id;
    private String facultyUnivId; // univid from Users
    private String facultyFullName; // ufullname from Users
    private String courseInfo; //Course + Term + Year format
    private LocalDateTime date;
    private String status;
    private String facultyRemarks;
    private String deanRemarks; //Node-1 feedback
    private Integer tcrId;      // offering of the request (used to attach the section label)

    public GradeModAdminSummaryDTO(Long id, String facultyUnivId, String facultyFullName, String courseInfo,
            LocalDateTime date, String status, String facultyRemarks, String deanRemarks, Integer tcrId) {
        this.id = id; this.facultyUnivId = facultyUnivId; this.facultyFullName = facultyFullName;
        this.courseInfo = courseInfo; this.date = date; this.status = status;
        this.facultyRemarks = facultyRemarks; this.deanRemarks = deanRemarks; this.tcrId = tcrId;
    }
}