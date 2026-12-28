-- =====================================================================
-- Migration 001: Sections (batchsections, termcoursesections, students.stdsecid)
-- Run in pgAdmin (Query Tool) on a RESTORED COPY first, then on production.
-- The whole script is one transaction: if anything fails nothing is changed.
-- Rollback: docs/migrations/001_sections_rollback.sql
-- Existing data is untouched: stdsecid is NULL for everyone, no section links exist,
-- so every existing offering is "generic" and behaves exactly as today.
-- =====================================================================
BEGIN;

-- (a) Needed so termcoursesections can reference (tcrid, tcrcrsid, tcrtrmid) with a composite FK.
CREATE UNIQUE INDEX IF NOT EXISTS termcourses_id_crs_trm_uq
  ON ec2.termcourses (tcrid, tcrcrsid, tcrtrmid);

-- (b) Sections belong to a batch for its whole life.
CREATE SEQUENCE IF NOT EXISTS ec2.batchsections_seq;

CREATE TABLE ec2.batchsections (
  secid            bigint PRIMARY KEY DEFAULT nextval('ec2.batchsections_seq'),
  secbchid         bigint      NOT NULL REFERENCES ec2.batches (bchid),
  secname          varchar(10) NOT NULL,
  seccapacity      integer,
  secrowstate      bigint      NOT NULL DEFAULT 1,
  seccreatedby     bigint,
  seccreatedat     timestamp,
  seclastupdatedby bigint,
  seclastupdatedat timestamp,
  CONSTRAINT batchsections_batch_name_uq UNIQUE (secbchid, secname),
  CONSTRAINT batchsections_batch_id_uq   UNIQUE (secbchid, secid)   -- target of students composite FK
);
ALTER SEQUENCE ec2.batchsections_seq OWNED BY ec2.batchsections.secid;

-- (c) Student -> section (single nullable column). The composite FK makes the DB refuse
--     a section that belongs to another batch. NULL stdsecid skips the check (existing students).
ALTER TABLE ec2.students ADD COLUMN stdsecid bigint;
ALTER TABLE ec2.students
  ADD CONSTRAINT students_batch_section_fk
  FOREIGN KEY (stdbchid, stdsecid) REFERENCES ec2.batchsections (secbchid, secid);

-- (d) Offering -> section(s). An offering with NO rows here is "generic" (serves everyone).
CREATE SEQUENCE IF NOT EXISTS ec2.termcoursesections_seq;

CREATE TABLE ec2.termcoursesections (
  tcsid     bigint PRIMARY KEY DEFAULT nextval('ec2.termcoursesections_seq'),
  tcstcrid  bigint NOT NULL,
  tcssecid  bigint NOT NULL REFERENCES ec2.batchsections (secid),
  tcscrsid  bigint NOT NULL,   -- copy of termcourses.tcrcrsid, kept in sync by the FK below
  tcstrmid  bigint NOT NULL,   -- copy of termcourses.tcrtrmid, kept in sync by the FK below
  CONSTRAINT termcoursesections_offering_fk
    FOREIGN KEY (tcstcrid, tcscrsid, tcstrmid)
    REFERENCES ec2.termcourses (tcrid, tcrcrsid, tcrtrmid),
  CONSTRAINT termcoursesections_offering_sec_uq UNIQUE (tcstcrid, tcssecid),
  CONSTRAINT termcoursesections_sec_crs_trm_uq  UNIQUE (tcssecid, tcscrsid, tcstrmid) -- one offering per section per course per term
);
ALTER SEQUENCE ec2.termcoursesections_seq OWNED BY ec2.termcoursesections.tcsid;

CREATE INDEX termcoursesections_tcr_idx ON ec2.termcoursesections (tcstcrid);
CREATE INDEX students_section_idx       ON ec2.students (stdbchid, stdsecid);

-- If the application connects with a DIFFERENT database user than the one you run this as,
-- uncomment and replace APP_USER:
-- GRANT SELECT, INSERT, UPDATE, DELETE ON ec2.batchsections, ec2.termcoursesections TO APP_USER;
-- GRANT USAGE, SELECT ON ec2.batchsections_seq, ec2.termcoursesections_seq TO APP_USER;

COMMIT;

-- ---------------------------------------------------------------------
-- Verification (run after COMMIT; expected results in comments)
-- ---------------------------------------------------------------------
-- SELECT count(*) FROM ec2.batchsections;                          -- 0
-- SELECT count(*) FROM ec2.termcoursesections;                     -- 0
-- SELECT count(*) FROM ec2.students WHERE stdsecid IS NOT NULL;    -- 0
-- SELECT column_name, data_type FROM information_schema.columns
--   WHERE table_schema='ec2' AND table_name='students' AND column_name='stdsecid';  -- bigint
