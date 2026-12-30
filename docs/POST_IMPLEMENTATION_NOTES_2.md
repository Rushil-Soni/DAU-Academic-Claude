# Sections V2 — Post-implementation notes (branch `sections-v2`)

Status: **NOT TESTED** (code is compiled and run by the team; the build sandbox has no Maven). Plan: `docs/SECTIONS_TODO_V2.md`.

## 1. Schema (fixed by the team, `docs/migrations/001_sections_v2.sql`)
Applied verbatim; the app never alters it. Rollback: `001_sections_v2_rollback.sql` (deletes all section data). `002_pending_uploads.sql` is unchanged from the earlier work.

## 2. Things to be aware of (highlighted)
- **No backfill.** A `tcrid` with no rows in `termcourses_sections` is a *legacy unsectioned* offering (treated as section `'X'`, using `termcourses.tcrfacultyid` / `tcrslot`). A null `studentregistrationcourses.section` is a legacy registration. No backfill script exists; do not assume one.
- **`termcourses.tcrfacultyid` is left at 0 for sectioned courses.** The faculty of a section is `termcourses_sections.tcrfacultyid`; the two are not kept in sync.
- **`'X'` is reserved**: never assigned to a student; in `termcourseavailablefor` it means "all sections".
- **Electives and add/drop are section-less** (`section = 'X'`). The code accepts a section parameter (default `'X'`) so sections can be added later.
- **Institute vs program classification**: by course type name containing "INSTITUTE" (none exist yet). Change in `SectionResolver.basisOf`.

## 2a. TO TEST (not yet checked) - HIGHLIGHT
> **TEST T1: a registration with no section on a sectioned course is visible to every faculty member of that course.**
> A `studentregistrationcourses.section` that is NULL (legacy row, or created by an allocation upload) on an offering that has `termcourses_sections` rows is shown to *all* faculty teaching any section of it (grade lists, upload validation, modification requests, registrations list), because otherwise nobody could grade that student. **Not yet verified.** How to test: take a sectioned offering (e.g. tcrid 6021, sections A and B with different faculty), set one registration's `section` to NULL, log in as each faculty member and confirm the student appears for both, while students with section A appear only for the A teacher and B only for the B teacher. Decide afterwards whether this leniency is what the team wants.

## 2b. Institute core / Program core sections (future)
Students carry two letters (`section_institute`, `section_program`). For Institute core and Program core courses the two letters may be the **same or different** (e.g. a student can be institute section A and program section B). Currently no Institute-core/Program-core course types or data exist; a dedicated course type will be added later. Until then every course is classified as *program* (letter `section_program`). When the type exists, adjust `SectionResolver.basisOf` (today: course type name contains "INSTITUTE") to the real course type, and nothing else needs to change.

## 3. Rules carried over (unchanged)
- Session variables (`CRSID`/`TRMID`/`TCRID`/`examTypeId`) kept in `GradeController` / `GradeModRequestController`.
- Phase 1.5 items left as they are: hard-coded terms 51/35/78, the `"Autumn" ==` string compare, the DEAN/REGISTRAR login, course file name by course code.
- No capacity check.
- `sections.enabled` rollout/rollback switch stays (`@Value("${sections.enabled:false}")`, default off).
- Not built: slot-clash checks (a colleague owns them) and the Term-78 validation report. Test data is local and not in the repo.
- Tests skipped; every change is flagged **NOT TESTED**.

## 4. Change log
- Phase 0: branch `sections-v2` from `eff54f0`; migrations and docs added; `.gitignore` allows `docs/migrations/*.sql`.
- Phase 1/2 (partial): grade-by-`tcrid` refactor ported (commits `dcdc029`, `f470dd9` of the old branch). New entities/columns (`TermCourseSections`, `Students.sectionInstitute/sectionProgram`, `StudentRegistrationCourses.section`, `TermCourseAvailableFor.section`). `FacultyScope` service: ownership check on `/grades/view|upload-options|upload|update`, `/faculty/registrations`, `/faculty/grade-statistics`; students filtered to the faculty's sections (grade lists, upload validation, modification requests, registrations list); dashboard shows sectioned offerings with "— Section A, B"; statistics show own sections plus the whole course. **NOT TESTED.**
  - Registrations with a null section on a sectioned offering are visible to every faculty member of that offering (otherwise nobody could grade them).
  - **The migration `001_sections_v2.sql` must be applied before running this build**, because the entities map the new columns (even with `sections.enabled=false`).
  - Set `sections.enabled=true` in `application.properties` to turn on section scoping, dashboard sections; default is off (legacy behaviour).
- Phase 3: `StudentSectionService` + batch roster page (`/admin/master-maintenance/batches/{id}`): per-student institute/program letter boxes with a confirm tick for overwrites, section summary per kind, bulk CSV (`stdinstid,section_institute,section_program`; blank = unchanged, `-` = clear, overwrite tick), auto-split of unassigned students (blocks or round-robin, never touches existing letters). Letters 1-2 chars A-Z, `X` refused. **NOT TESTED.**
  - Deviations from the plan: auto-split has no preview step (it is non-destructive, it only fills blanks); the original student-import CSV (`/batches/{id}/import`) does not yet read section columns; use the section CSV afterwards. Showing the letters on student profile/dashboard is still open.
- Phase 4 (part 1): Edit Term Courses has a "Sections" column; `/admin/term-courses/sections?tcrid=` edits `termcourses_sections` rows (section, slot, faculty, room) for Core/IP offerings. Rules: letters 1-2 A-Z, unique per course, `X` not mixed with letters, slot required, faculty optional (warning), room <= 10 chars, a section with registered students cannot be removed. Saving sets `termcourses.tcrfacultyid = 0`; the main Core/IP save no longer overwrites faculty/slot of offerings that have section rows. This single editor serves both Institute-core and Program-core courses; **no separate Institute/Program blocks yet** (no institute course types exist). **NOT TESTED.**
- Phase 5: `SectionResolver` (student letter -> section row; else the 'X' row; else blocked with a message; no rows = legacy). Core registration page shows the section/instructor/slot/room under the title (or a red message) and the server re-resolves the section on save (posted values ignored for core/project rows). Backlog/grade-improvement/audit/project: a "Section for each course" box on the additional-courses page (`secpref_<tcrid>`), own section pre-selected; the choice is stored in `studentregistrationcourses.section` and may be changed later on the same page. The additional-courses page JavaScript was **not** modified (the section box lives outside the dynamic rows). **NOT TESTED.**
- Phase 6: electives and add/drop stay **section-less**; `termcourseavailablefor` rows are written with section `'X'` (entity default). Seat counters now match `(tcrid, bchid, section)` with `'X'` as the default (two-argument calls still work). `findForElectiveRegSave` only considers `'X'` rows. Allocation uploads ported from the old branch (all-or-nothing transaction with stored failures in `ec2.pendinguploads`, admin Force upload, Discard) with `ElectiveAllocationHelper` simplified (one offering per course code; ambiguity is reported, never guessed). Uploads have no Section column; registrations created by uploads leave `section` null. Navbar links for the two upload pages restored (plus the student Add/Drop link fix `/student/addDrop`). **NOT TESTED.**
- Phase 7/8 (partial): faculty name on grade screens for sectioned offerings ("Dr X (Section A, B)", all section teachers for non-teachers); section info on the grade view page; Section column on the faculty registrations list; student profile shows institute/program letters. **NOT TESTED.**
- Phase 7/8 (rest): dean/registrar inbox shows "(Section A, B)" (sections the requesting faculty teaches) after the course; request-details page has a Section column per student; admin Term Courses listing has a Sections column; batch student list and its Excel export have Institute/Program section columns; roster exports: admin Excel (`/admin/term-courses/sections/roster?tcrid=`, button on the Sections page, all sections) and faculty CSV (`/faculty/registrations/export?tcrid=`, own sections only, button on the registrations page). **NOT TESTED.**

## 4. On hold
- **Institute-core / Program-core split on Edit Term Courses** (separate blocks for the two kinds): waiting for the new course type. The Sections editor already works for every core course meanwhile.
- Section CSV columns in the original student-import CSV (use the batch page's section CSV after importing).
- Slot-clash checks (a colleague owns them), capacity checks (not wanted), Phase 1.5 items, automated tests.
