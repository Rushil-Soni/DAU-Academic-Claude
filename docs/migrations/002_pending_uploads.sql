-- 002: storage for admin allocation uploads that stopped with errors (so the admin can come back later).
-- Run in pgAdmin (restored copy first). Rollback: 002_pending_uploads_rollback.sql
BEGIN;
CREATE SEQUENCE IF NOT EXISTS ec2.pendinguploads_seq;
CREATE TABLE IF NOT EXISTS ec2.pendinguploads (
  pupid          bigint PRIMARY KEY,
  puptype        varchar(30)  NOT NULL,          -- ELECTIVE_REG | ADD_DROP
  pupfilename    varchar(300),
  pupdata        bytea        NOT NULL,          -- the uploaded Excel file
  pupstatus      varchar(15)  NOT NULL,          -- PROCESSING | FAILED | DONE | DISCARDED
  puperrors      text,                            -- one line per problem row
  pupappliedrows integer,
  pupskippedrows integer,
  pupforced      boolean      NOT NULL DEFAULT false,
  pupcreatedby   bigint,
  pupcreatedat   timestamp    NOT NULL DEFAULT now(),
  pupupdatedat   timestamp
);
-- at most one unresolved upload per type
CREATE UNIQUE INDEX IF NOT EXISTS pendinguploads_one_open_uq
  ON ec2.pendinguploads (puptype) WHERE pupstatus IN ('PROCESSING','FAILED');
-- GRANT SELECT, INSERT, UPDATE, DELETE ON ec2.pendinguploads TO <app_user>;
-- GRANT USAGE ON SEQUENCE ec2.pendinguploads_seq TO <app_user>;
COMMIT;
