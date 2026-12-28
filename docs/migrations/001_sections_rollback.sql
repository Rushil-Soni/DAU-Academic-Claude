-- Rollback for 001_sections.sql. Safe only while no section data is needed.
-- Deletes all section data. Does not touch any pre-existing table data except dropping students.stdsecid.
BEGIN;
DROP TABLE IF EXISTS ec2.termcoursesections;
ALTER TABLE ec2.students DROP CONSTRAINT IF EXISTS students_batch_section_fk;
DROP INDEX IF EXISTS ec2.students_section_idx;
ALTER TABLE ec2.students DROP COLUMN IF EXISTS stdsecid;
DROP TABLE IF EXISTS ec2.batchsections;
DROP SEQUENCE IF EXISTS ec2.termcoursesections_seq;
DROP SEQUENCE IF EXISTS ec2.batchsections_seq;
DROP INDEX IF EXISTS ec2.termcourses_id_crs_trm_uq;
COMMIT;
