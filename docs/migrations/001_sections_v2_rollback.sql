-- Rollback for 001_sections_v2.sql. DELETES all section data (rows of termcourses_sections and the four new columns).
-- Take a backup first. Does not touch any other data.
BEGIN;
DROP INDEX IF EXISTS ec2.uq_tca_tcrid_bchid_section;
ALTER TABLE ec2.termcourseavailablefor DROP COLUMN IF EXISTS section;
ALTER TABLE ec2.studentregistrationcourses DROP COLUMN IF EXISTS section;
ALTER TABLE ec2.students DROP COLUMN IF EXISTS section_program, DROP COLUMN IF EXISTS section_institute;
DROP TABLE IF EXISTS ec2.termcourses_sections;
COMMIT;
