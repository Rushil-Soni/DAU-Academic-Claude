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
- Phase 6: electives and add/drop stay **section-less**; `termcourseavailablefor` rows are written with section `'X'` (entity default). Seat counters now match `(tcrid, bchid, section)` with `'X'` as the default (two-argument calls still work). `findForElectiveRegSave` only considers `'X'` rows. Allocation uploads ported from the old branch (all-or-nothing transaction with stored failures in `ec2.pendinguploads`, admin Force upload, Discard) with `ElectiveAllocationHelper` simplified (one offering per course code; ambiguity is reported, never guessed). Uploads have no Section column; registrations created by uploads leave `section` null. Navbar links for the two upload pages restored (the Add/Drop student link fix and "Courses by Term (Sections)" link from the old branch came with the navbar file; **the "Courses by Term (Sections)" link points to `/admin/courses/term`, which does not exist in this branch yet - remove or build it in Phase 8**). **NOT TESTED.**
