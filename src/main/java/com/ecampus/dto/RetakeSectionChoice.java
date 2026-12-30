package com.ecampus.dto;

import java.util.List;

/** One drop-down on the "additional courses" page: which section of a course a retake student sits in. */
public record RetakeSectionChoice(Long tcrid, String courseCode, String courseTitle,
                                  List<Option> options, String selected) {
    public record Option(String section, String label) { }
}
