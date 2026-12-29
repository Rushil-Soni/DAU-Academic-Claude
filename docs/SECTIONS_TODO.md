# DAU Academic System — "Sections" Implementation To-Do

Scope: add sections (A, B, C…) to batches, assign them to students, and let one course in one term be taught by different instructors in different sections.
Basis: the repository in `DAU-Academic-System.zip`, the two generated PDFs (query catalogue, data dictionary) and the audit done in this chat.
Nothing here has been run against a live database. Line numbers are approximate; method names are the reliable reference.

**Status (2026-12-19):** decisions D1-D7 confirmed (defaults). Phase 0 answered by the owner. Phase 1 implemented on branch `sections` except the items the owner deferred (see `docs/POST_IMPLEMENTATION_NOTES.md`). Not yet compiled here (no Maven Central access from the build sandbox): please run `./mvnw clean compile` and the manual checks in the notes.

---

## 0. Locked decisions and the design they imply

| # | Decision | Source |
|---|---|---|
| L1 | A section belongs to a **batch** and never changes for the whole program (and after). No academic-year dimension. | you |
| L2 | A course in one term may have **different instructors in different sections** (IT214: A → X, B → Y). | you |
| L3 | Student → section is a **single column** `students.stdsecid` (nullable). | design |
| L4 | **Offering = one `termcourses` row** (already has one `tcrfacultyid`). Per-section teaching = several `termcourses` rows for the same course and term. Registrations (`srctcrid`) and grades (`egcrstt1.tcrid`) already hang off the offering, so they need no change. | design |
| L5 | `termcoursesections` links an offering to the section(s) it serves. **An offering with no links is "generic" = serves everyone** (this is how all existing data keeps working). | design |
| L6 | A student with `stdsecid IS NULL` (legacy batches) can only use **generic** offerings. | design |

### Decisions D1-D7 — CONFIRMED by the owner (all defaults accepted)

| # | Question | Proposed default |
|---|---|---|
| D1 | **Offerings are shared across batches today.** `TermsController.add` keeps one `crsid → tcrid` map for *all* active batches, so one offering serves every batch that takes the course. Keep that for generic offerings? | Yes. Generic offerings stay shared; section offerings are per section (section ids are batch-specific, so they are never shared across batches). |
| D2 | Backlog / grade-improvement / audit students come from older batches and have no section for the course. Which offering do they join? | Any offering of that course in the current term, chosen by the student. Pre-select the one linked to their own section if one exists, else the generic one. Capacity counts against the offering they take. |
| D3 | Are **electives** taught per section? | No: electives stay batch-level (seats stay in `termcourseavailablefor`). Only the allocation upload gets an explicit `tcrid`/section column. Revisit if electives are ever split. |
| D4 | Registration windows (`registrationopenfor`: term + batch + type) per section? | No. Windows stay per batch. |
| D5 | Relative grading / statistics across sections of one course? | Per-offering statistics by default, plus a course-and-term rollup report. |
| D6 | Lab or tutorial sub-groups (A1/A2), several instructors on one offering? | Out of scope. Schema leaves room (`secparentid`, an offering-instructors table) but nothing is built. |
| D7 | Should new term creation create per-section offerings automatically? | No. It creates generic offerings exactly as today. A "Split by section" action on the term-courses edit page does the splitting (safer, reversible). |

---

## 1. How the 12 workflows you listed map to the code

| Your name | Controllers / services (templates) | Impact |
|---|---|---|
| **grade** | `faculty/GradeController`, `FacultyDashboardController`, `GradeService`/`GradeServiceImpl` (`faculty_v2/*`) | **High** — breaks on 2+ offerings (see Phase 1, 7) |
| **gradeMod** | `faculty/FacultyGradeModController`, `GradeModificationService` (`faculty/faculty-*.html`) | Low — label/ambiguity only |
| **gradeModRequest** | `faculty/GradeModRequestController` → `GradeServiceImpl.createGradeModificationRequest` | Medium — session-based context, no student-in-offering check |
| **adminGrade** (assumed = dean/registrar approvals) | `grademodadmin/GradeModAdminController` (`grademodadmin/*`) | Low — labels only; the grade write is by `tcrid` so it is safe |
| **batches** | `admin/BatchesController` (legacy) and `admin/MasterMaintenanceController` + `MasterMaintenanceServiceImpl` (`mm_batch_*`), `StudentProfile`/`StudentInfo` views | **High** — this is where sections are created and assigned |
| **course** | `admin/CourseController` (catalogue; `/admin/courses/term` + Excel) | Low — catalogue is course-level. The term listing/Excel needs section + instructor columns |
| **openRegistration** | `OpenRegistrationController`, `OpenAddDropController`, `OpenDropOnlyController`, `OpenElectiveRegistrationController`, `OpenRegistrationService` | **None** (window stays per batch, D4) |
| **reports** (assumed = Excel exports, results, graduation reports) | `ExportToExcel`, `ElectiveRegistrationDownloadController`, `AddDropDownloadController`, `ComputeResultController`, `StudentResultService`, graduation controllers | Medium for the exports; none for results/graduation |
| **specifyOpenFor** | `SpecifyOpenForController`, `SpecifyOpenForService` | Medium — `addTCAfromTCR` copies every elective offering of the term to a batch |
| **termCourses** | `TermCoursesController`, `TermsController`, `SemestersController` (`termcourses`, `edit-termcourses`, `semestercourses`) | **High** — duplicate guard, one-offering-per-course map, `scrtcrid` pointer |
| **studentRegistration** | `student/StudentRegistrationController`, `StudentRegistrationService`, `SemesterCoursesRepository` | **High** — core-course resolution and form trust |
| **electiveRegistration** | `student/ElectiveRegistrationController`, `ElectiveRegistrationService`, `student/AddDropController`, admin `ElectiveRegistrationSave/Download`, `AddDropSave/Download` | Medium — lookups by `crscode` + `.get(0)` |

"adminGrade" and "reports" are interpretations; tell me if you meant something else and I will re-audit.

---

## 2. Phase 0 — Pre-flight checks on the live database (before any code)

The repo has no DDL and `ddl-auto=none`, so these facts can only come from the database.

- [x] **0.1** Is there a unique constraint/index that forbids two offerings of one course in one term?
  ```sql
  SELECT indexdef FROM pg_indexes WHERE schemaname='ec2' AND tablename='termcourses';
  SELECT conname, pg_get_constraintdef(oid) FROM pg_constraint WHERE conrelid='ec2.termcourses'::regclass;
  ```
  **Result (confirmed on the live DB):** only the primary key on `tcrid` and the foreign key `tcrtrmid → terms(trmid)`. No unique constraint on `(tcrtrmid, tcrcrsid)`, so nothing needs dropping and two offerings of one course in one term are already allowed by the database.
- [x] **0.2** Is `termcoursecredits` a table or a view? (Joined by `tcctcrid` in 6 SPI/CPI queries.) Same check for `coursegroupcourses` and `scheme_spl_grade_imprv`. If `termcoursecredits` is a **table**, every new offering needs a row there or its credits/SPI will be missing.
  **Result:** all three (`termcoursecredits`, `coursegroupcourses`, `scheme_spl_grade_imprv`) are **BASE TABLES**. So every new offering (e.g. created by "Split by section") **must get its `termcoursecredits` row**. This is now a hard requirement of Phase 4 (4.1).
  ```sql
  SELECT table_name, table_type FROM information_schema.tables
  WHERE table_schema='ec2' AND table_name IN ('termcoursecredits','coursegroupcourses','scheme_spl_grade_imprv');
  ```
- [x] **0.3** Are there already duplicate `(term, course)` offerings? **Result: none.**
  ```sql
  SELECT tcrtrmid, tcrcrsid, count(*) FROM ec2.termcourses GROUP BY 1,2 HAVING count(*) > 1;
  ```
- [x] **0.4** How are ids generated? **Result: no column defaults/sequences on termcourses, students, batches — ids are app-generated (`MAX+1`).** The new tables use their own sequences (Phase 2); existing `MAX+1` sites stay as they are. Code uses `MAX(id)+1` in many places. Check defaults/sequences on `termcourses`, `students`, `batches`, `studentregistrationcourses`.
  ```sql
  SELECT table_name, column_name, column_default FROM information_schema.columns
  WHERE table_schema='ec2' AND column_default IS NOT NULL AND table_name IN ('termcourses','students','batches');
  ```
- [ ] **0.5** Size of batch 165 and its current term state: students (`stdbchid=165`), semesters, registrations in the latest term.
- [x] **0.6** Backup / restore point: done by the owner. Still run all DDL on a restored copy first.
- [x] **0.7** D1-D7 decided (defaults).

Exit: a short note of the answers; Phase 2 DDL adjusted accordingly.

---

## 3. Phase 1 — Safe refactors that do NOT need sections (do these first)

These remove single-offering assumptions and fix an authorization gap. They are behaviour-neutral today and are required before sections exist. Ship and test them on their own.

### 1.1 Make the grade service work from `tcrid`, not `(crsid, trmid)` — DONE
Today `getStudentGrades(crsid, trmid, …)`, `getGradeDistribution(crsid, trmid, …)` and `checkIfGradesExist(crsid, trmid, …)` resolve the offering through `TermCoursesRepository.findTcridByCrsidAndTrmid`, which returns a single `Long` and throws `IncorrectResultSizeDataAccessException` as soon as a course has two offerings in a term.
- [ ] Change the three signatures to take `tcrid` (the SQL inside is already keyed by `tcrid` after resolution).
- [ ] Callers to update: `GradeController` (`/view`, `/update/form`, `/reviseIGrade/form`, `/chart-data`, `/approval/status`, the `currentTcrid` fallback), `FacultyDashboardController` (grade statistics, past courses).
- [ ] `grade_statistics.html` and `past_courses_form.html` already post `tcrid`; the controllers must stop re-deriving `(crsid, trmid)` and use it.
- [ ] Delete `findTcrid` (no callers) and `findTcridByCrsidAndTrmid`; add `findTcridsByCrsidAndTrmid` returning `List<Long>` for admin screens only.
- Acceptance: with two `termcourses` rows for the same `(crs, trm)` in a test DB, every faculty grade page loads for its own `tcrid` and never throws.

### 1.2 Stop using session state as the course context — CANCELLED (owner prefers the session-variable approach)
**Not done.** `GradeController` keeps `CRSID/TRMID/TCRID/examTypeId` in the session. Known limitation: two tabs on two offerings of one course can cross over. Only the (course, term) -> tcrid lookups that break with several offerings were changed.

`GradeController` stores `TCRID`, `CRSID`, `TRMID`, `examTypeId` in the HTTP session; `GradeModRequestController.submit…` reads them back. A faculty member who teaches sections A and B of the same course (same `crsid`/`trmid`, different `tcrid`) and has two tabs open can submit a grade-mod request against the wrong offering.
- [ ] Put `tcrid` and `examTypeId` in a hidden form field (or path variable) on every grade form: `view_grade`, `modify_grade`, `revise_IGrade`, `upload_grade`.
- [ ] `GradeModRequestController`: read `tcrid` from the request, verify ownership (1.3), never from the session.
- [ ] Remove the `CRSID`/`TRMID` session writes; derive names from `tcrid` when rendering.

### 1.3 One strict ownership check on every faculty route — DEFERRED (owner decision)
**Not implemented now.** For now the system assumes `tcrfacultyid != null` always holds. The edge case (unassigned offerings are open to every faculty; `/grades/*` has no owner check) is tracked in `docs/POST_IMPLEMENTATION_NOTES.md`.

`GradeController` (`/grades/*`) has **no** check that `tcrfacultyid` equals the logged-in user. The dashboard routes (`/faculty/registrations`, upload course) check, but only when `tcrfacultyid != null`, so an unassigned offering is open to everyone.
- [ ] Add `OfferingAccessGuard.requireOwned(tcrid, uid)`: deny if the offering has no faculty or a different faculty.
- [ ] Apply to all `/grades/*` (view, upload, update, revise, chart, request, approval/status), `/faculty/registrations`, `/faculty/uploadCourseFile` and the course-file upload.
- [ ] Dean/registrar approval endpoints are not offering-scoped; leave them on `@PreAuthorize`.
- Acceptance: faculty X gets 403 on faculty Y's `tcrid` for every route above.

### 1.4 Harden `createGradeModificationRequest` — DONE
- [ ] Verify each selected student is actually registered in `tcrid` (it currently only checks the student exists).
- [ ] Take the "present grade" from `egcrstt1`, not from the posted DTO.

### 1.5 Other items found on the way — ALL DEFERRED/DECLINED (owner decisions, see POST_IMPLEMENTATION_NOTES.md)
- [ ] `FileServiceImpl`: course outline PDF is saved as `<courseCode>.pdf` per year/semester → sections overwrite each other. Include `tcrid` in the file name.
- [ ] `FacultyDashboardController.showCurrentSemesterCourses` hardcodes term `51` (the `globalConstantsService.getCurrentTermId()` call is commented out). Restore it.
- [ ] `TermCourseAvailableForRepository.getForAddDrop` hardcodes `tc.tcrtrmid=78`. Make it a parameter.
- [ ] `SpecifyOpenForService.getSemNoByBchTrm` compares strings with `term=="Autumn"` (reference equality, always false). Use `.equals`.
- [ ] Dean and registrar probably cannot log in: `security.default-success-urls` only defines STUDENT/FACULTY/ADMIN, so `RoleAwareSuccessHandler` returns `/login?error`. Add DEAN and REGISTRAR, otherwise grade-mod approvals cannot be tested.
- [ ] `CourseController.showTermCourseSelector` returns view `term_courses`, which I could not find under `src/main/resources/templates`. Verify whether that page works at all.
- [ ] Add a minimal automated test setup (the repo has no `src/test`): resolver, grade service and ownership guard tests.

---

## 4. Phase 2 — Schema, entities, repositories — IMPLEMENTED (needs owner to run the SQL and compile)
SQL: `docs/migrations/001_sections.sql` (+ `001_sections_rollback.sql`). Code: `BatchSections`, `TermCourseSections`, `Students.stdsecid`, `BatchSectionsRepository`, `TermCourseSectionsRepository`, `StudentsRepository` (section methods), `OfferingResolverRepository`, `service/OfferingResolver` (switch `sections.enabled`, default false). Not wired into any workflow yet (that starts in Phase 3+).

### 2.1 DDL (run on a restored copy first)
```sql
-- (a) allow composite FK from termcoursesections
CREATE UNIQUE INDEX IF NOT EXISTS termcourses_id_crs_trm_uq
  ON ec2.termcourses (tcrid, tcrcrsid, tcrtrmid);

-- (b) sections belong to a batch for its whole life
CREATE TABLE ec2.batchsections (
  secid          bigint PRIMARY KEY,            -- from a sequence
  secbchid       bigint NOT NULL REFERENCES ec2.batches (bchid),
  secname        varchar(10) NOT NULL,          -- 'A','B','C'
  seccapacity    integer,
  secrowstate    bigint NOT NULL DEFAULT 1,     -- same soft-delete convention as other tables
  seccreatedby   bigint, seccreatedat timestamp,
  seclastupdatedby bigint, seclastupdatedat timestamp,
  UNIQUE (secbchid, secname),
  UNIQUE (secbchid, secid)                      -- target for students composite FK
);
CREATE SEQUENCE ec2.batchsections_seq OWNED BY ec2.batchsections.secid;

-- (c) student -> section (one column)
ALTER TABLE ec2.students ADD COLUMN stdsecid bigint;
ALTER TABLE ec2.students
  ADD CONSTRAINT students_batch_section_fk
  FOREIGN KEY (stdbchid, stdsecid) REFERENCES ec2.batchsections (secbchid, secid);
-- MATCH SIMPLE: stdsecid NULL skips the check, so existing students are untouched.
-- The DB now refuses a student in a section of another batch.

-- (d) offering -> section(s)
CREATE TABLE ec2.termcoursesections (
  tcsid     bigint PRIMARY KEY,
  tcstcrid  bigint NOT NULL,
  tcssecid  bigint NOT NULL REFERENCES ec2.batchsections (secid),
  tcscrsid  bigint NOT NULL,                    -- kept in sync by the composite FK below
  tcstrmid  bigint NOT NULL,
  FOREIGN KEY (tcstcrid, tcscrsid, tcstrmid)
    REFERENCES ec2.termcourses (tcrid, tcrcrsid, tcrtrmid),
  UNIQUE (tcstcrid, tcssecid),
  UNIQUE (tcssecid, tcscrsid, tcstrmid)         -- a section gets one offering per course per term
);
CREATE SEQUENCE ec2.termcoursesections_seq OWNED BY ec2.termcoursesections.tcsid;
```
- [x] Phase 0.1: no unique constraint on `(tcrtrmid, tcrcrsid)` exists, so nothing to drop.
- [ ] `students` composite FK needs `stdbchid` not-null semantics only when `stdsecid` is set (already true under MATCH SIMPLE).
- [ ] Keep migrations as numbered SQL files under `docs/migrations/` (no Flyway/Liquibase in the repo). Write the rollback script next to each.

### 2.2 JPA layer (follow the package/naming conventions)
- [ ] `model/BatchSections` (`@Table(name="batchsections", schema="ec2")`, audit fields like `Batches`).
- [ ] `model/TermCourseSections` (`@Table(name="termcoursesections", schema="ec2")`).
- [ ] `model/Students`: add `stdsecid` (`@Column`) and a read-only `@ManyToOne` to `BatchSections`.
- [ ] `repository/BatchSectionsRepository`: `findBySecbchidAndSecrowstateGreaterThanOrderBySecname`, `existsBySecbchidAndSecname`, `countStudents(secid)`, `countOfferings(secid)`.
- [ ] `repository/TermCourseSectionsRepository`: `findByTcstcrid`, `findByTcssecid`, `deleteByTcstcrid`.
- [ ] `StudentsRepository`: `updateSection(stdid, secid)`, `findByBatchAndSection`, `findUnsectionedByBatch`, `countBySection`.
- [ ] Replace `MAX(id)+1` with the new sequences for the two new tables (do not copy the old pattern; it can collide).

### 2.3 The one resolver (single source of truth)
Create `service/OfferingResolver` and a matching repository query. Rules:
1. ActiveTermCourses = active `termcourses` for `(crsid, trmid)`.
2. If the student has a section `S`: an active term course qualifies if it is **linked to S**, or it is **generic** and no active term course for this course/term is linked to S.
3. If `stdsecid IS NULL`: only generic active term courses qualify.
4. Prefer the section-linked offering; if still ambiguous, fail loudly (never `.get(0)` silently).
```sql
SELECT tc.tcrid, 1 AS linked           -- offerings linked to the student's section
FROM ec2.termcourses tc
WHERE tc.tcrcrsid = :crsid AND tc.tcrtrmid = :trmid AND tc.tcrrowstate > 0
  AND EXISTS (SELECT 1 FROM ec2.termcoursesections x WHERE x.tcstcrid = tc.tcrid AND x.tcssecid = :secid)
UNION ALL
SELECT tc.tcrid, 0 AS linked           -- generic fallback, only if the section has no ACTIVE offering of the course
FROM ec2.termcourses tc
WHERE tc.tcrcrsid = :crsid AND tc.tcrtrmid = :trmid AND tc.tcrrowstate > 0
  AND NOT EXISTS (SELECT 1 FROM ec2.termcoursesections x WHERE x.tcstcrid = tc.tcrid)
  AND NOT EXISTS (SELECT 1 FROM ec2.termcoursesections y
                    JOIN ec2.termcourses t2 ON t2.tcrid = y.tcstcrid
                   WHERE y.tcssecid = :secid AND y.tcscrsid = :crsid AND y.tcstrmid = :trmid
                     AND t2.tcrrowstate > 0)
ORDER BY linked DESC, tcrid;            -- NO LIMIT: all matching ActiveTermCourses are returned
```
The application (`OfferingResolver`) takes the best `linked` tier and **throws `AmbiguousOfferingException` if that tier holds more than one offering**; it never picks the lowest id silently. Students without a section use a separate query that returns generic offerings only. Implemented in Phase 2.
- [ ] Wrap it in a `sections.enabled` property: when false, the resolver returns the legacy `scrtcrid`. This is the rollout switch and the rollback.
- Acceptance tests (unit + DB): sectioned student → own offering; unsectioned student → generic only; section with no specific offering → generic; two equally good ActiveTermCourses → `AmbiguousOfferingException` (never a silent pick); a soft-deleted section offering does not block the generic fallback; no candidate → empty (not an exception).

---

## 5. Phase 3 — batches (and the "course" admin views) — IMPLEMENTED (3.4 course views move to Phase 4; compile and test on the owner side)
Code: `service/BatchSectionService`, `dto/master/SectionSummaryDTO`, section endpoints in `MasterMaintenanceController`, `mm_batch_detail.html` (sections card, per-student dropdown, auto-split, CSV assign), `mm_batches_list.html` (Sections column), optional `section` column in the student CSV import, section shown on student profile/dashboard and faculty/admin student-info (via `Students.section`).

Sections are created and assigned here. Two UIs manage batches today: the legacy `BatchesController` (`/admin/batches`) and Master Maintenance (`/admin/master-maintenance/batches`). Add sections to **Master Maintenance** (it already owns the student CSV import) and just link to it from the legacy page.

### 3.1 Section management screens
- [ ] `MasterMaintenanceController` + `MasterMaintenanceService(Impl)`: list/add/rename/set capacity for sections of a batch (`GET/POST /admin/master-maintenance/batches/{id}/sections`).
- [ ] Soft-delete only (`secrowstate`). Block deletion while students or offerings are linked.
- [ ] Rule: sum of `seccapacity` ≤ `bchcapacity` (warn on mismatch).
- [ ] `mm_batch_detail.html`: section column + filter in the student list; section summary (count per section, unassigned count).
- [ ] `batches.html` / `BatchViewDTO` / `BatchesRepository.getAllBatchesDetailsRaw` + `getAllBatchesMasterDetails` / `searchBatchesMasterDetails`: add `section_count`.

### 3.2 Assigning students (the 2023 batch already exists, so this is needed)
- [ ] Bulk assign by CSV (`stdinstid, section`) — new endpoint; reject unknown ids, unknown sections, ids from another batch; show a preview and a result report.
- [ ] Auto-split helper (round-robin or roll-number ranges) with preview and confirm.
- [ ] Manual single-student change from the student/batch detail page.
- [ ] `importStudentsFromCsv`: accept an optional `section` column (`getCol(record, "section", "stdsection", "sec")`), resolve by `(bchid, name)`, row-level error when unknown, set `student.setStdsecid`. Update the format card in `mm_batch_import.html`. Note the existing import **rejects existing student ids**, which is why the bulk-assign endpoint above is separate.
- [ ] Guard: moving a student to another batch (`stdbchid` change) must clear or reassign `stdsecid` in the same update (the composite FK enforces it).
- [ ] Audit columns on every change.

### 3.3 Where the section must be visible
- [ ] Student profile and dashboard (`student-profile.html`, `student-dashboard.html`).
- [ ] Faculty `StudentInfoController` / `student-info.html`.
- [ ] Admin graduation-requirements student list (informational).

### 3.4 course
- [ ] `CourseController` catalogue (create/edit/archive/list/Excel): **no change**, it is course-level.
- [ ] `/admin/courses/term` listing and `/term/excel`: add **Section(s)** and **Instructor** columns (the Excel already prints the assigned faculty). Fix the missing `term_courses` template (see 1.5).

---

## 6. Phase 4 — termCourses (admin side of offerings) — IMPLEMENTED (compile and test)
Done: section labels on the edit page, the term-courses list, `/admin/courses/term` and its Excel (3.4); `/admin/term-courses/sections` page (create section offering with its own instructor, link/unlink sections, delete unused section offering); `termcoursecredits` row copied for each new offering; pull-electives skips section-linked electives. Not done (by design, D7): automatic per-section offerings in term creation (`TermsController.add`), "Merge" is the Delete offering action.

### 4.1 `TermCoursesController`
- [ ] **Listing** (`getAllTermCoursesDetailsRaw`, `TermCoursesViewDTO`): add section(s) and instructor so two offerings of one course are distinguishable.
- [ ] **Edit page** (`editTermCourses`, `edit-termcourses.html`): show core/IP rows grouped by course with one row per offering; show linked sections; faculty/slot/marks stay per offering (the save endpoint already works per `tcrid`).
- [ ] **Add elective**: replace `existsByTcrtrmidAndTcrcrsid` with a check for `(term, course, section-set)`; allow a second offering of the same course only when it is linked to different sections.
- [ ] **Delete offering** (`deleteByTcrid`, electives only today): block when registrations, `termcourseavailablefor` rows or grades exist for it; delete its `termcoursesections` rows first.
- [ ] **Pull electives from previous year** (`pullElectives`): copy **generic** electives only. Do not copy section links: sections are fixed per batch and last year's links point to other batches' sections. Admin relinks.
- [ ] **New: "Split by section"** action on the edit page. For a chosen core course and batch: create one `termcourses` row per section (copy `tcrmarks`, `tcrslot`, `tcrroundlogic`, `tcrtype`, `crstype`, status), insert `termcoursesections`, leave faculty empty for the admin to fill, keep the original generic row if other batches still use it (D1), otherwise retire it.
- [ ] **New: "Merge"** (reverse) so a mistaken split can be undone before registrations exist.
- [ ] If Phase 0.2 says `termcoursecredits` is a table: insert credit rows for every new offering here.

### 4.2 `TermsController.add` (create term from schemes)
Today one `crsidToTcrid` map is shared across all active batches, and each batch's `semestercourses.scrtcrid` points to that single offering.
- [ ] D7 default: **no behaviour change**: still creates generic offerings.
- [ ] Optional checkbox "create per-section offerings for sectioned batches": key the map by `(crsid, secid|0)`; for a sectioned batch create one offering per section; generic offerings stay shared across batches.
- [ ] `semestercourses.scrtcrid`: still written (generic offering, or null if all offerings are section-specific). **Treat it as deprecated**: after Phase 5 nothing reads it for sectioned students.

### 4.3 `SemestersController` / `semestercourses.html`
- [ ] `getAllSemesterCoursesDetailsRaw`: show the number of offerings and the sections for each batch-semester course.

---

## 7. Phase 5 — studentRegistration  (DONE, awaiting compile/test)

Approach (differs from the first sketch, to keep the `sections.enabled=false` rollback intact): the raw queries and `CourseRegistrationDTO.scrtcrid` are **unchanged**; `StudentRegistrationService` post-processes each row through `OfferingResolver`. With the switch off the resolver returns the legacy `scrtcrid`, so behaviour is identical to before.

- [x] **Core / project rows:** `getCoreCoursesBySemester(sem, studentId)` and `getProjectInternshipCoursesBySemester(sem, studentId)` resolve the offering from the student's section (generic if none). No offering / ambiguous: row kept with an explanatory label and no tcrid, and the save is refused with a clear message.
- [x] **Backlog / grade improvement / audit (cross-batch retakes):** the pool is EVERY active offering of the course in the current term (`OfferingResolver.retakePool`), whichever batch or section it was created for. No admin step. Each course is shown once per offering; the student's own section's offering (else generic) comes first. Courses with no offering this term are not listed. Eligibility for the retake is unchanged (checked on the student side already).
- [x] **Server-side validation** (`validateOfferings`, both save paths): posted tcrid must equal the resolved offering for core/project, or be in the retake pool for backlog/GI/audit; duplicate course in one submission rejected; errors are flashed to the student.
- [x] **Blocked offerings:** `blockedTcrIds` now compares resolved tcrids; course-level blocking (`blockedCourseIds`) was already present and is what stops duplicates across offerings.
- [x] **Already registered:** the registered offering (`srctcrid`) is shown, and the other offerings of that course are removed from the pick lists.
- [x] **Templates:** section and instructor shown under the course title in `-edit.html` and `-additional.html` (carried into the JS "selected" rows via `data-title`).
- [x] **Not implemented on purpose:** capacity check against `seccapacity` (user decision).
- [x] `TermCoursesRepository.getOCourses/getOTermCourses/getOBCourses/getGICourses`: no Java caller exists (only the declarations), so nothing to change; leave as is.
- [x] `StudentRegistrationCoursesRepository.findRegisteredStudentsByTcrid` etc. need no change.

---

## 8. Phase 6 — electiveRegistration, addDrop, openRegistration, specifyOpenFor  (DONE, untested; see POST_IMPLEMENTATION_NOTES I)

### 6.1 openRegistration (`OpenRegistrationController`, `OpenAddDrop…`, `OpenDropOnly…`, `OpenElective…`, `OpenRegistrationService`)
- [ ] **No code change** (D4). `registrationopenfor` stays `(term, batch, type)`.
- [ ] Note for the tests: these controllers use `TermRepo.findMaxTrmid()` as "current term". Confirm that stays correct when new terms are created.

### 6.2 specifyOpenFor (`SpecifyOpenForService.addTCAfromTCR`)
- [ ] Today it copies **every** elective offering of the term into `termcourseavailablefor` for the batch. Filter to generic electives plus offerings linked to that batch's sections.
- [ ] Fix `getSemNoByBchTrm` (`==` vs `.equals`).
- [ ] D3 default keeps seats per `(tcr, batch)`. If electives are ever sectioned: add `tcasecid` to `termcourseavailablefor`, include it in `findByTcridAndBchid`, `incrementBookedCount`, `decrementBookedCount`, and the unique key.

### 6.3 Student elective registration (`ElectiveRegistrationService`, `ElectiveRegistrationController`)
- [ ] `findCoursesBySlot(termId, "ELECTIVE", batchId)` lists by offering. Add the section predicate (generic or linked to the student's section) so students do not see other sections' offerings of the same elective.
- [ ] `coursepreferences.tcrid` already stores the offering: no change.
- [ ] Remove the debug `System.out.println` lines while editing.

### 6.4 Admin allocation upload (`ElectiveRegistrationSaveController`, `AddDropSaveController`)
Both read an Excel with `(student id, crscode)` and call `findForElectiveRegSave(bchid, trmid, crscode)`, then take `.get(0)`.
- [ ] Accept an optional `tcrid` (or `section`) column. If the course has more than one candidate offering for that batch and the column is missing → row error, never `.get(0)`.
- [ ] `incrementBookedCount` / `decrementBookedCount` use the resolved `tcrid`.

### 6.5 Student add/drop (`AddDropController`)
- [ ] `canAdd` list (from `remainingCrs`) must apply the section predicate.
- [ ] `addTcrids` are already offering ids: no schema change.

---

## 9. Phase 7 — grade, gradeMod, gradeModRequest, adminGrade (faculty side)  (DONE, untested; see POST_IMPLEMENTATION_NOTES J)

Everything already writes/reads by `tcrid`; Phase 1 removed the `(crsid, trmid)` lookups. What is left:

| Route / screen | What to do |
|---|---|
| `FacultyDashboardController` dashboard (`faculty_v2/dashboard.html`) | Show section(s) next to each course; `findFacultyCoursesInTerm` / `getCoursesForFacultyInTerm` return section labels and `tcrid` (the latter has no `tcrid` today). |
| `/faculty/registrations` (`course_registrations.html`) | Add section column per student. |
| `/grades/upload*` + CSV (`validateCsvGrades`, `saveOrUpdateGrades`) | No logic change. Add a test: a section B student in section A's CSV is reported "not registered". |
| `/grades/view`, `/update`, `/reviseIGrade`, `/chart-data` | Done in Phase 1; show section in the page header. |
| Grade statistics (`grade_statistics.html`) | Dropdown label `code - name` becomes `code - name (Section A)`; add a **course-level rollup** across sections (D5): join `egcrstt1` to `termcourses` on `tcrid` (the grade's offering), then group by `(tc.tcrcrsid, tc.tcrtrmid, grade)`; count only `tc.tcrrowstate > 0` and active grade rows (`row_st > 0`) so retired or merged offerings cannot inflate the totals. |
| `GradeModRequestController` / `createGradeModificationRequest` | Phase 1.2–1.4. |
| Faculty status pages (`faculty-pending`, `faculty-completed`, `faculty-request-details`) and `GradeModificationService.getFormattedCourseInfo` | Course label → `CODE - Name, Term Year — Section 2023: A, B`; generic offerings omit the section part (or show `— General` when the course has several offerings that term); the instructor is added only when it is needed to tell offerings apart; never prints `null`. |
| `GradeModRequestsRepository` (`findPendingByFaculty`, `findCompletedByFaculty`, `findRequestsForDean`, `findRequestsForRegistrar`) and `GradeModSummaryDTO`/`GradeModAdminSummaryDTO` | Attach the offering label (aggregated per `tcrid`, never a row-multiplying join) so two requests for the same course are distinguishable. |
| Dean / registrar screens (`grademodadmin/*`) | Show the new label. The approval itself writes `egcrstt1` by `(tcrid, stdid)`, so it is section-safe as is. |
| `/faculty/uploadCourseFile` | File name per offering (Phase 1.5). |
| SPI/CPI and result queries | No change (they join by `tcrid`). Confirm `termcoursecredits` (0.2). |

---

## 10. Phase 8 — reports

| Report | What to do |
|---|---|
| `ExportToExcel.save` via `ElectiveRegistrationDownloadController` | Student sheet: add a **Section** column (`StudentsRepository.findStudentRegistrationDetails`). Course sheet (`findElectiveCoursesByTerm`) and seats sheet (`findAvailableElectivesDetails`): include `tcrid` and instructor so duplicate `CourseID` rows can be told apart. The allocation upload (6.4) must round-trip this id. |
| `AddDropDownloadController` / `saveAddDrop` | Same: section column on students, `tcrid` on the seats sheet; fix the hardcoded term in `getForAddDrop`. |
| `CourseController /term/excel` | Section + instructor columns (3.4). |
| `ComputeResultController` / `ComputeResultService.computeResult(strid)` | No change (per semester, per student). Also fix: `createdby` is hardcoded and `ssrid` uses `max+1`. |
| `StudentResultService`, graduation requirements (`StudentGraduationRequirementsService`, admin controller) | No change (course- and student-level). |
| **New:** section roster (students per section per batch) and offering roster (students per offering with section) as Excel exports. | Add to Master Maintenance and the faculty dashboard. |

---

## 11. Phase 9 — data migration, rollout, rollback

1. [ ] Apply DDL (2.1) with `sections.enabled=false`. Deploy Phase 1 code first and let it run for a cycle.
2. [ ] Create sections for batch 165 (and any other sectioned batch). Assign students (3.2). Verify counts per section against `bchcapacity`.
3. [ ] Past terms: leave **generic**. Only if you want per-section statistics for old terms, link historic offerings to sections via a one-off script (optional).
4. [ ] Next term: create the term as today, then use "Split by section" for the courses that really have per-section instructors; assign faculty (4.1).
5. [ ] Turn on `sections.enabled=true` for the resolver in a test environment with a copy of production data; run the test matrix below; then production.
6. [ ] **Rollback:** set `sections.enabled=false` (resolver falls back to `scrtcrid`); the new tables and `stdsecid` stay unused. Do not drop them until a full term has passed without issues.
7. [ ] Regenerate the two PDFs (query catalogue, data dictionary) and update the README (it is one line today).

### Risks to watch
- Mixed batches in one course: if a generic offering is shared by batches 2022 and 2023 and 2023 is split, 2022 must still resolve to the generic one (rule 2.3 covers this; test it explicitly).
- A section with students but no offering for a core course → student sees no course. Add an admin warning ("section X has no offering for course Y in term T").
- `termcoursecredits` as a table (0.2).
- Concurrency of `MAX(id)+1` in places this work touches; prefer sequences.

---

## 12. Test matrix (write these before Phase 5 lands)

| # | Scenario | Expected |
|---|---|---|
| T1 | Course with 2 offerings (A→X, B→Y); faculty X opens grades of own `tcrid` | Only section A students; no exception |
| T2 | Faculty X opens Y's `tcrid` on every `/grades/*` route | 403 |
| T3 | Faculty with both sections' offerings, two tabs | Each submit goes to the right offering (no session cross-over) |
| T4 | Student in section B registers core course | Gets Y's offering; form with A's `tcrid` is rejected |
| T5 | Student with `stdsecid` NULL | Gets generic offering only |
| T6 | Section with no specific offering | Falls back to generic |
| T7 | Backlog student from batch 2022 in the current term | Can pick any offering; capacity counted on the one chosen |
| T8 | CSV grade upload with a student from the other section | Reported "not registered", not saved |
| T9 | Grade-mod request for a student not in the offering | Rejected |
| T10 | Dean/registrar approval | `egcrstt1` changed for the right `(tcrid, student)`; label shows section |
| T11 | Elective Excel upload with an ambiguous `crscode` | Row error unless `tcrid` given |
| T12 | `sections.enabled=false` | Behaviour identical to today for all flows |
| T13 | Student moved to another batch | Section cleared/reassigned; DB FK stays valid |
| T14 | Section/CSV import with unknown section name | Row-level error |
| T15 | SPI/CPI for a split course | Credits present (0.2), values unchanged |

---

## 13. Suggested order of work (each step shippable)
1. Phase 0 checks → decisions D1–D7.
2. Phase 1 (refactors + ownership + small bugs) — no sections needed.
3. Phase 2 (schema, entities, resolver behind `sections.enabled=false`).
4. Phase 3 (create sections, assign students, CSV).
5. Phase 4 (termCourses: listing, edit page, Split/Merge).
6. Phase 5 (student registration + resolver on).
7. Phase 6 (electives, add/drop, specifyOpenFor).
8. Phase 7 and 8 (faculty labels, rollup, exports).
9. Phase 9 (rollout) and docs refresh.
