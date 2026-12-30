-- 001 (V2): Sections. Team-supplied schema, applied verbatim. Rollback: 001_sections_v2_rollback.sql
-- Notes:
--  * One termcourses row per course per term; sections live in termcourses_sections.
--  * A single non-sectioned offering uses section 'X'; multi-section offerings use 'A','B','C',...
--  * tcrfacultyid is nullable with no FK because termcourses uses 0/NULL for unassigned faculty.
--  * room_no is the classroom per section.
--  * termcourseavailablefor.section: 'X' = open to all sections; 'A','B',... = specifically allotted.
BEGIN;
CREATE TABLE IF NOT EXISTS ec2.termcourses_sections (
    tcsid BIGSERIAL PRIMARY KEY, tcrid BIGINT NOT NULL, section VARCHAR(2) NOT NULL,
    slot BIGINT, tcrfacultyid BIGINT, room_no VARCHAR(10),
    CONSTRAINT uq_termcourses_sections_tcrid_section UNIQUE (tcrid, section),
    CONSTRAINT fk_termcourses_sections_tcrid FOREIGN KEY (tcrid) REFERENCES ec2.termcourses (tcrid)
        ON UPDATE CASCADE ON DELETE CASCADE);
ALTER TABLE ec2.students ADD COLUMN IF NOT EXISTS section_institute VARCHAR(2), ADD COLUMN IF NOT EXISTS section_program VARCHAR(2);
ALTER TABLE ec2.studentregistrationcourses ADD COLUMN IF NOT EXISTS section VARCHAR(2);
ALTER TABLE ec2.termcourseavailablefor ADD COLUMN IF NOT EXISTS section VARCHAR(2) DEFAULT 'X';
CREATE UNIQUE INDEX IF NOT EXISTS uq_tca_tcrid_bchid_section ON ec2.termcourseavailablefor (tcatcrid, tcabchid, UPPER(TRIM(COALESCE(section, 'X')))) WHERE tcabchid IS NOT NULL;
COMMIT;
