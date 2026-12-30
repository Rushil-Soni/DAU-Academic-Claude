# DAU Academic System — "Sections" Plan V2 (replaces the schema approach of V1)

Scope, decisions L1–D7 and the phase list of `SECTIONS_TODO.md` stand. **Only the implementation changes**, because the schema is now fixed by the team.
Nothing here has been compiled or run. The schema below is implemented **exactly as given** and is never altered by the app.

## 0. The fixed schema (verbatim in `docs/migrations/001_sections_v2.sql`)

| Object | Change | Meaning |
|---|---|---|
| `ec2.termcourses_sections` (new) | `tcsid BIGSERIAL PK, tcrid FK→termcourses (cascade), section varchar(2), slot bigint, tcrfacultyid bigint, room_no varchar(10)`, `UNIQUE(tcrid, section)` | Per-offering, per-section slot / faculty / room. `'X'` = single unsectioned offering; `'A','B',…` = sections. |
| `ec2.students` | `+ section_institute varchar(2)`, `+ section_program varchar(2)` | The student's section for institute courses and for program courses. |
| `ec2.studentregistrationcourses` | `+ section varchar(2)` | Section the student sits in for that registered course. |
| `ec2.termcourseavailablefor` | `+ section varchar(2) DEFAULT 'X'` + unique index `(tcatcrid, tcabchid, UPPER(TRIM(COALESCE(section,'X')))) WHERE tcabchid IS NOT NULL` | `'X'` = batch open to all sections; letter = that section only. |

**Dropped from the old branch:** `batchsections`, `termcoursesections`, `students.stdsecid`, "one extra `termcourses` row per section", section capacity, the offering resolver and `SectionSql`.
**Kept as-is:** `ec2.pendinguploads` (migration 002). It has no link to any section object, so it needs no schema change; only its Java service is simplified.

## 1. Locked decisions (all confirmed)

| # | Decision |
|---|---|
| S1 | One `termcourses` row per course per term. Sections live only in `termcourses_sections`. `tcrid` stays the unit for grades (`egcrstt1`), registrations (`srctcrid`) and seats. |
| S2 | For a sectioned course `termcourses.tcrfacultyid` is left **0**. Slot / faculty / room come from `termcourses_sections`. A `tcrid` with **no** rows there is legacy: use `termcourses.tcrfacultyid` / `tcrslot` as today. |
| S3 | No backfill. No rows = legacy `'X'`; null `studentregistrationcourses.section` = legacy. |
| S4 | Section letters: 1–2 chars, uppercased, e.g. `A`. `'X'` is reserved and can never be assigned to a student. There is no master list; the letters in use come from the data. |
| S5 | Which student column applies: **institute** courses use `section_institute`, **program** courses use `section_program` (see open item O1 for how a course is classified). The admin can edit faculty and sections for both kinds on Edit Term Courses. |
| S6 | Student section handling: if the student's letter exists in the course's rows use it; else use the `'X'` row if there is one; else block with a clear message. Null section on a course that has only letter rows → block. |
| S7 | Backlog / grade-improvement / audit students pick any section of the course in the current term (their own letter pre-selected). The choice is stored in `studentregistrationcourses.section`. |
| S8 | Electives and add/drop are **section-less** (open per batch). `termcourseavailablefor.section` stays `'X'`. Code accepts a section parameter defaulting to `'X'` so sections can be added later. Specify Open For stays as it is (it only copies electives today). |
| S9 | Faculty see and grade only students whose registration section is one of their sections. Dashboard: one card per `tcrid`, listing the faculty's sections (sections taught by the same person are merged). Statistics: per own section, plus a whole-course total. The ownership check (old 1.3) is implemented as part of this. |
| S10 | Slot-clash checking and the Term-78 validation report are **not** built (a colleague owns them). Test data stays local and is not committed. |
| S11 | Earlier rules still stand: the session-variable approach in `GradeController` / `GradeModRequestController`; Phase 1.5 items left as they are (terms 51/35/78, `"Autumn" ==`, DEAN/REGISTRAR login); no capacity check; `sections.enabled` rollout/rollback switch (default false); tests skipped and flagged "NOT TESTED". |

## 2. What I keep from the old branch (`sections`, untouched)
- Phase 1 grade-by-`tcrid` refactor and `createGradeModificationRequest` validation (cherry-pick `dcdc029`, `f470dd9`).
- Stored allocation-upload failures, force and discard (service rewritten without section SQL).
- Navbar fixes (Courses by Term, upload pages, Add/Drop link), `.gitignore` fix for `docs/migrations/*.sql`.
- The `term_courses.html` page and the Excel export (columns rewritten).
- The old branch is **not modified**. Work goes to a new branch `sections-v2` cut from `eff54f0`.

## 3. Phases

### Phase 0 — Branch, migrations, docs
- [ ] Branch `sections-v2` from `eff54f0`; carry `.gitignore` fix.
- [ ] `docs/migrations/001_sections_v2.sql` = your DDL verbatim; `001_sections_v2_rollback.sql` = drop index, drop the four columns / the table (written by me, run on a copy first).
- [ ] `002_pending_uploads.sql` + rollback copied unchanged.
- [ ] `docs/SECTIONS_TODO_V2.md` (this file) and `docs/POST_IMPLEMENTATION_NOTES_2.md` with: the earlier rules (S11), "no backfill" and "faculty 0 for sectioned courses" (S2, S3), the not-built items (S10), deferred items, the NOT TESTED list, rollback.

### Phase 1 — Grade workflows by `tcrid` + faculty scoping
- [ ] Port the Phase-1 commits (session variables kept).
- [ ] `FacultyScope` helper: `sectionsOf(tcrid, uid)`; true owner if `termcourses.tcrfacultyid = uid` (legacy) or a `termcourses_sections` row has `tcrfacultyid = uid`.
- [ ] Apply to `/grades/*`, `/faculty/registrations`, upload routes: 403 if not an owner. Student lists, grade views, grade-modification requests and registrations are filtered to the faculty's sections (full list for legacy `tcrid`).
- [ ] `FacultyDashboardController.findFacultyCoursesInTerm` extended: `tcrfacultyid = uid OR EXISTS (section row with uid)`.

### Phase 2 — Entities, repositories, resolver
- [ ] `model/TermCourseSections` (`@GeneratedValue(IDENTITY)` for `tcsid`, `roomNo`).
- [ ] `Students`: `sectionInstitute`, `sectionProgram`. `StudentRegistrationCourses`: `section`. `TermCourseAvailableFor`: `section` (default `'X'`).
- [ ] `TermCourseSectionsRepository`: by `tcrid`, by `(tcrid, section)`, faculty tcrids, delete by `tcrid`, upsert helpers.
- [ ] `service/SectionResolver`: `basisOf(course)` → INSTITUTE | PROGRAM; `sectionFor(student, tcrid)` implementing S6; `rowsFor(tcrid)`. When `sections.enabled=false` it returns "legacy / no section" everywhere.
- [ ] Removed: `BatchSections`, old `TermCourseSections`, `OfferingResolver(+Repository)`, `SectionSql`, related DTOs.

### Phase 3 — Batches: assigning student sections (Master Maintenance)
- [ ] No create/rename/delete of sections and no capacity.
- [ ] `mm_batch_detail`: two columns per student (Institute section, Program section) with drop-downs. Choices = A–Z letters already in use in the batch, plus a free text "new letter" field; `X` refused; changing an existing value needs a confirm tick.
- [ ] Bulk CSV `stdinstid, section_institute, section_program` (either column optional), with preview and a result report, rejecting ids of other batches.
- [ ] Auto-split for each kind separately (blocks or round-robin) over students without a value, with preview.
- [ ] Student CSV import accepts optional `section_institute` / `section_program`.
- [ ] Section summary per batch (counts per letter, unassigned) replaces the old section table. Show the two letters on student profile, dashboard and student info.

### Phase 4 — Term courses (admin)
- [ ] **Edit Term Courses**: core courses split into "Institute core" and "Program core" blocks. Each course has a **Sections** editor over `termcourses_sections`: add/edit/remove rows of (section, slot, faculty, room). The admin can therefore control sections and faculty for both kinds, whatever the default classification says.
- [ ] Validation on save: slot required; faculty may be blank (warning); letters unique per course; `'X'` cannot be mixed with letters; `termcourses.tcrfacultyid` set to 0 when rows exist.
- [ ] Listing, `/admin/courses/term` and the Excel export show `A: Dr X, slot 1, CEP102; B: …`. Delete offering blocked when registrations or grades exist; section rows cascade.
- [ ] Pull electives from last year copies `termcourses` only (electives are section-less).

### Phase 5 — Student registration
- [ ] Core / project rows keep their single `scrtcrid`. A section is resolved per student via `SectionResolver`; the page shows "Section A · Instructor · slot · room" under the title. Block with a message if S6 fails.
- [ ] Backlog / grade-improvement / audit: one row per section of the course for the current term; own section first. The posted section is stored in `studentregistrationcourses.section`.
- [ ] On save the server re-validates: core rows must equal the resolved section; retake rows must be an existing row of that `tcrid`; duplicates rejected.

### Phase 6 — Electives, add/drop, uploads
- [ ] Elective list, add/drop list and Specify Open For: behave as today; new `termcourseavailablefor` rows are written with `section = 'X'`.
- [ ] Seat counters match on `(tcatcrid, tcabchid, COALESCE(section,'X'))` with `'X'` as the default parameter.
- [ ] `AllocationUploadService` and `ElectiveAllocationHelper` simplified (one offering per course code, no section SQL). All-or-nothing transaction, stored failures, force and discard stay.
- [ ] Registrations created by uploads leave `section` null.

### Phase 7 — Faculty and grade screens
- [ ] Labels now come from the faculty's own rows: "— Section A, B". Whole-course view has no suffix.
- [ ] Grade upload / view / modification / registrations lists filtered by section (Phase 1 helper).
- [ ] Grade statistics: own sections' distribution plus the whole-course total (join `egcrstt1` → registration of that student in that `tcrid` → section).
- [ ] Dean / registrar lists show the section of the student in the request.

### Phase 8 — Reports and Excel
- [ ] Student and seat exports gain section columns (institute, program, per-course section). Section roster export.

### Phase 9 — Rollout and docs
- [ ] Rollout and rollback notes (`sections.enabled`, rollback SQL).
- [ ] Regenerate the PDFs and UML diagrams for the new approach.

## 4. Open items
- **O1 — institute vs program classification (RESOLVED).** Today `coursetypes` has no "Institute Core" type; "Program Core" (ctpid 23) exists, plus CORE (1, 14, 18), Specialization Core (18, 24-26). Institute/Program Core types will be added later. Rule: a course is an **institute** course when its course type name (`coursetypes.ctpname`) contains "INSTITUTE" (e.g. a future "Institute Core"); every other core course is a **program** course. The rule lives in one place (`SectionResolver.basisOf`), so it is a one-line change. The admin's control on Edit Term Courses is the Sections editor (sections, faculty, slot, room per course), which works for both kinds regardless of classification. No schema change.
- **O2 — `termcourses.tcrslot`.** For legacy rows it stays the slot. For sectioned rows the slot comes from `termcourses_sections`. Slot-clash logic is not touched.
- **O3 — Phase 2 test run.** I assume your Term 78 data is loaded locally. I will not run SQL, and the app is compiled by you.
