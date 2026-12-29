# Post-implementation notes (Sections project)

Things deliberately **not** done, or to be revisited, with the owner's decisions recorded. Update this file as phases land.

## A. Deferred / declined items from Phase 1

| # | Item | Decision | What remains |
|---|---|---|---|
| A1 | **Ownership check on faculty routes** (was 1.3) | Not implemented now. System assumes `tcrfacultyid != null` always holds. | **TO DO LATER:** add a strict `requireOwned(tcrid, uid)` guard to all `/grades/*`, `/faculty/registrations`, `/faculty/uploadCourseFile`. Handle the edge case of an offering with no assigned faculty (today `FacultyDashboardController` only checks ownership when `tcrfacultyid != null`, and `/grades/*` has no check at all, so any logged-in faculty who knows a `tcrid` can open it). Deny when faculty is null or different. |
| A2 | Course outline file name `<courseCode>.pdf` (`FileServiceImpl`) | Keep as is. One course file per course regardless of sections or instructors. `tcrid` must not appear in file names (not visible to faculty). | Nothing planned. Note: with several sections, the last upload overwrites; accepted. |
| A3 | `FacultyDashboardController.showCurrentSemesterCourses` hardcodes term 51 (and `past-courses` hardcodes 35) | Keep: application is in testing mode, makes sample data easy to see. | **Owner will fix later:** use `globalConstantsService.getCurrentTermId()`. |
| A4 | `TermCourseAvailableForRepository.getForAddDrop` hardcodes `tcrtrmid=78` | Keep (testing mode). | **Owner will fix later:** make the term a parameter. |
| A5 | `SpecifyOpenForService.getSemNoByBchTrm` uses `term=="Autumn"` (reference equality, always false) | Keep for now. | **Owner will fix later:** use `.equals`. |
| A6 | DEAN / REGISTRAR login redirect (`security.default-success-urls` lacks DEAN/REGISTRAR) | Not touched: being implemented by a different person in a different way. | Do not interfere. |
| A7 | `CourseController.showTermCourseSelector` returns view `term_courses` | Verify first (see B below). | Template does not exist in this repo (checked on the `sections` branch). Decide whether to create it or remove the route. |
| A8 | Minimal automated tests (repo has no `src/test`) | Later. | Resolver tests, grade-service tests (two offerings of one course), grade-mod validation tests. |

## B. How to verify whether the `/admin/courses/term` page works

1. In `src/main/resources/templates` search for `term_courses.html` (any subfolder). On the `sections` branch **there is none** (`find src -name "term_courses*"` returns nothing).
2. Log in as ADMIN and open `/admin/courses/term` (the "Term courses" page of the Courses admin). If it renders, the template lives somewhere outside the repo (deployed copy); if you get a Thymeleaf `TemplateInputException: Error resolving template [term_courses]` (HTTP 500), the page is broken in the repo.
3. `/admin/courses/term/excel?termId=<id>` does not need the template and should still download `term_courses.xlsx`.
4. If it is broken: either add `templates/term_courses.html` (a table of term courses with assigned faculty; Phase 3.4 will add Section and Instructor columns) or point the route to an existing page.

## C. Other items to remember (from the audit)

- Ids are app-generated with `MAX(id)+1` (confirmed: no DB defaults/sequences). Collision risk under concurrent requests. New section tables will use sequences; old sites unchanged.
- `termcoursecredits` is a **base table** (Phase 0.2): every new offering created by "Split by section" or term creation must also get its `termcoursecredits` row, or SPI/CPI will miss the credits.
- No unique constraint on `termcourses(tcrtrmid, tcrcrsid)` in the DB (Phase 0.1); only PK `tcrid` and FK `tcrtrmid -> terms`. Two offerings of one course in a term are already allowed by the database; app-level duplicate guards (`existsByTcrtrmidAndTcrcrsid`) are the only thing preventing them today.
- `application.properties` contains a real DB password. Move to environment variables and rotate if ever committed (the repo is currently public on GitHub).

## D. Phase 1 — what changed (for review)

Owner preference: keep the original **session-variable approach** (`CRSID`, `TRMID`, `TCRID`, `examTypeId`) in `GradeController` / `GradeModRequestController`, and do not remove anything that does not hinder Sections. Only the minimum was changed:

- `GradeService.getStudentGrades / getGradeDistribution / checkIfGradesExist` take `tcrid` instead of `(crsid, trmid)`. `GradeController` passes the session/URL `tcrid` (`currentTcrid(session)` or the `tcrid` request parameter).
- `GradeController.viewStatus` no longer looks the offering up by (course, term); it uses the `tcrid` parameter (and also stores it as `TCRID` in the session) or `currentTcrid(session)`.
- `GradeController.currentTcrid` keeps its (course, term) fallback but only uses it when exactly one offering exists. Normally `TCRID` is already in the session.
- `TermCoursesRepository`: removed unused `findTcrid` and the single-result `findTcridByCrsidAndTrmid`; added list-returning `findTcridsByCrsidAndTrmid`. `TermsController` uses the first element, as before.
- `FacultyDashboardController` passes `tcrid` to the grade service.
- `GradeServiceImpl.createGradeModificationRequest`: rejects students not registered in that `tcrid`; takes the present grade from `egcrstt1` instead of the posted form.
- **Known limitation of the session approach (accepted):** the session holds one course context, so a faculty member with two tabs open on two different offerings (e.g. sections A and B of one course) can submit a grade-mod request against the offering of the tab that was opened last. Revisit with the ownership work (A1) if it becomes a problem.
- Templates `modify_grade`, `revise_IGrade`, `upload_grade` and `GradeModRequestController` are back to their original form.

### Manual test checklist for Phase 1 (nothing was compiled or run in the build sandbox)
1. `./mvnw clean compile` passes.
2. Faculty dashboard: View / Upload / Modify / Revise I-grade / Approval status open for a course.
3. Upload grades by form and by CSV for one course; "already uploaded" guard still works.
4. Modify grade -> request created; status page shows it.
5. Past courses page and grade statistics page show data.
6. Admin: `/admin/grades/select` -> upload / modify / revise flows still reach the right course.
7. (Needs test DB) Create a second `termcourses` row for the same course and term: all pages above still load for each `tcrid` and never throw.

## E. Phase 2 notes

- **Run `docs/migrations/001_sections.sql` BEFORE starting the application.** `Students` now maps `stdsecid`; every query on `Students` selects that column and fails with "column stdsecid does not exist" until the SQL has run.
- `sections.enabled` is read with a default (`@Value("${sections.enabled:false}")`), so `application.properties` needs no change. Add `sections.enabled=true` only when the resolver is wired in (Phase 5) and tested.
- `StudentsRepository.updateSection` is a `@Modifying` native update: callers must run inside a `@Transactional` method.
- The resolver throws `OfferingResolver.AmbiguousOfferingException` when several offerings match equally well (e.g. two generic offerings of one course in one term). Phase 0.3 found none today.
- If the app connects as a different DB user than the one used in pgAdmin, uncomment the GRANT lines in the migration.
- `OfferingResolverRepository` is a second repository on the `TermCourses` entity, used only for the resolver queries.

## F. Phase 3 notes

- **Where to use it:** Admin > Master Maintenance > Batches > (batch) "Students" page. Create sections, then either auto-split (default is *Preview only*; untick to save), upload a `stdinstid,section` CSV (also preview-first), or pick a section per student in the roster.
- **Fixed sections:** changing a student who already has a section asks for confirmation and, in the CSV, needs "Correct existing assignments". Registrations and grades already recorded for the student are NOT moved. Auto-split never moves students who already have a section.
- **Removing a section** is a soft delete and is refused while students or offerings are linked. Re-adding the same name brings the old row back (the name is unique per batch in the database).
- **Section names** are upper-cased, 1 to 10 letters/digits. Capacity is optional; a warning (not an error) is shown when the capacities add up to more than the batch intake.
- **CSV import of new students** accepts an optional `section` column (existing section of that batch, otherwise the row is rejected). Existing students are handled by the separate assign-CSV.
- **Moving a student to another batch (plan 3.2 guard):** no screen in the application changes `students.stdbchid` today, so nothing to guard in code. The composite foreign key in the database already refuses a section of another batch. If a "move student" feature is added later it must clear or reassign `stdsecid` in the same update.
- **Not done in Phase 3 (deferred to Phase 4):** section(s) and instructor columns on `/admin/courses/term` and its Excel (the 3.4 "course" views); the legacy `/admin/batches` page only gets the Master Maintenance link implicitly, no section UI there.
- The batch list shows the number of active sections per batch; counts are fetched per batch (one small query each).

## G. Phase 4 notes (term courses and sections)

- **How to use:** Admin > Term Courses > Edit (term). Core/IP rows have a **Manage sections** button (a Section(s) column shows who each offering serves; "All" = general offering). On the sections page: *Create a section offering* (tick the sections one instructor teaches, pick the instructor, optional), *Add section* to an existing section offering, *remove* a section, *Delete offering*. Instructor, marks and slot of the new offering are then edited on the normal Edit Term Courses page, because it is an ordinary `termcourses` row.
- **Which sections are offered:** active sections of batches that have this course in a semester of this term (`semestercourses`). A section can serve only one offering of a course per term (database unique key).
- **General offering stays:** after a split the original offering is untouched and keeps serving everyone without a section-specific offering (other batches, unsectioned students, sections with no offering). It is not retired automatically.
- **Safety rules:** electives are not sectioned (D3); unlinking the last section or deleting is refused when registrations, grades, elective availability or semester-course pointers exist; create section offerings before registration opens, because existing registrations are not moved.
- **`semestercourses.scrtcrid`** still points to the general offering. Registration will use the resolver (Phase 5), not that pointer, once `sections.enabled=true`.
- **`termcoursecredits` (resolved):** checked on the live DB: no trigger exists, and the table has `tccid, tcctcrid, tcclectures, tcctutorials, tccpracticals, tcccreditpoints, tccmarks, audit..., tccrowstate`. Rows are therefore created outside this application. "Create section offering" now inserts the new offering's credit row by copying the source offering's row (falls back to the course catalogue values when the source has none); "Delete offering" removes it. `tccid` is generated with `MAX+1` like other ids.
- **WORTH CHECKING (existing, not caused by sections):** the newest `termcoursecredits` rows seen were created in June 2024 (up to `tcctcrid` 6011). If newer terms are in use and their offerings have no credit row, SPI/CPI for those terms is already missing credits today. Query: `SELECT count(*) FROM ec2.termcourses tc WHERE NOT EXISTS (SELECT 1 FROM ec2.termcoursecredits c WHERE c.tcctcrid = tc.tcrid);`
- `tcrid` is still generated with `MAX+1` (existing convention, no DB sequence); a duplicate is possible only if two admins create offerings in the same instant.
- **Section labels shown** on the term-courses list page, the Edit page, `/admin/courses/term` and its Excel.
- **`/admin/courses/term` template:** `CourseController` returned the view `term_courses`, which did not exist in the repo, so the page could not render. I created `templates/term_courses.html` (academic year and term selectors, course table with instructor and sections, Excel download). Replace it if the page is meant to look different.
- **Excel (`/term/excel`):** the old code wrote 7 cells per row under 5 headers; I added headers "Faculty Email" and "Check" for the two unlabeled columns and a new "Section(s)" column ("All" = general offering).

## H. Phase 5 notes (student registration)

- **Switch:** everything here is active only when `sections.enabled=true`. With it `false` (default) the queries, rows, labels and validation behave exactly as before.
- **Core / project courses:** follow the student's section; a student with no section gets generic offerings only. If a core course has no offering for the student (e.g. all offerings are section-specific and the student has no section), the edit page shows a message under the course and saving is refused until the admin assigns a section or adds a generic offering.
- **Backlog / grade improvement / audit:** the student can choose any active offering of the course this term, including another batch's section offering. Each choice is listed as its own row labelled `Section <batch: name> - <instructor>` or `General - <instructor>`; the student's own section's offering is listed first. Only one offering of a course can be registered (course-level blocking plus a server check). Admin intervention is not needed.
- **Pick lists** no longer show other offerings of a course already registered.
- **Validation:** posted tcrids are no longer trusted when sections are enabled (see `validateOfferings`). Existing registration rows (with `srcid`) keep the offering they were saved with.
- **Not done by design:** no capacity check against `seccapacity`.
- **Known limits:** (1) a student already registered before the switch is turned on keeps the legacy offering; nothing is moved. (2) The core edit page re-resolves on each load, so if an admin re-links sections after a student registered, the page may show a different offering than was saved (the saved one is still what grades use). (3) `semestercourses.scrtcrid` is still read, but only as the legacy fallback passed to the resolver.
- **TESTS SKIPPED (owner decision, 2026-12-26): NOT TESTED.** Phase 5 compiles but none of the scenarios below has been run. Do them before setting `sections.enabled=true` in production.
- **Tests to run:** student in section A, in section B, with no section; backlog course offered only to a junior batch's section; GI course with two offerings; tampered tcrid (edit the hidden field) rejected; switch off = same as before.

## I. Phase 6 notes (electives, add/drop, specifyOpenFor)

- **Not tested yet** (same as Phase 5). Compiles only if you confirm it; I could not build here.
- **Section predicate (`SectionSql.VISIBLE_TO_SECTION`):** an offering is visible to a student when it is linked to the student's section, OR it is generic AND no active offering of the same course and term is linked to the student's section. So a section-specific offering overrides the generic one; the two are never shown together. A student with no section sees generic offerings only. With `sections.enabled=false` the predicate is always true (old behaviour). Used by: student elective page (`findCoursesBySlot`), student add/drop list (`findByTrmAndBch`), allocation upload lookup (`findForElectiveRegSave`).
- **Seat counters (`termcourseavailablefor`):** stays keyed by `(tcrid, bchid)` (D3). `incrementBookedCount` / `decrementBookedCount` already filtered on both columns and the uploads pass the STUDENT's own batch, so a 2023 student never changes the 2024 row of a shared generic elective. New safety: both methods now return the number of rows updated and `ElectiveAllocationHelper.book/release` fail the upload when it is not exactly 1 (missing seat record or duplicate records for the same offering and batch).
- **Allocation uploads (`ElectiveRegistrationSaveController`, `AddDropSaveController`):** `.get(0)` is gone. The offering is looked up with the section predicate; zero or several matches stop the upload with a message naming the Excel row (the whole upload is now one transaction: on any error everything is rolled back and nothing is saved; this applies to ALL errors in these uploads, not only offering lookups). No new Excel column was needed because electives are not sectioned in practice.
- **specifyOpenFor (`addTCAfromTCR`):** with sections enabled it opens for a batch only the elective offerings that are generic or linked to a section of THAT batch. Batch level is deliberately a superset (the override rule applies per student when the list is shown).
- **Student elective preferences / add-drop POST:** the posted tcrids are still not validated against the visible list (existing behaviour; preferences only, the admin allocation is the authoritative step). Left as a follow-up.
- **Deliberately unchanged (owner rule, section 1.5):** `getForAddDrop` still hardcodes term 78, and `getSemNoByBchTrm` still compares `"Autumn"` with `==`.
- Electives cannot be linked to sections from the admin screen (D3), so in practice the predicate only matters if data is linked by hand.

### I.1 Allocation uploads: all-or-nothing, stored failures, admin override

- **SQL to run first:** `docs/migrations/002_pending_uploads.sql` (table `ec2.pendinguploads` + sequence; rollback script alongside; uncomment the GRANT lines if the app uses a different DB user). Without it the two upload pages fail.
- **Normal upload** (`AllocationUploadService`, used by `ElectiveRegistrationSaveController` and `AddDropSaveController`): the file is stored first, then processed as ONE transaction. Every bad row is collected and reported (not just the first); if there is any, everything is rolled back and nothing is saved. Blank rows are ignored. Students not found or without a registration for the current semester are reported per row instead of crashing.
- **Stored result:** the file and its error list stay in `pendinguploads` with status FAILED, so the page shows them again after the browser was closed or the admin logs in later. Only one unresolved upload per type can exist: the upload form is hidden until it is discarded or forced. If the server dies mid-run the upload shows as "interrupted" (nothing was saved) and can be discarded or forced.
- **Force upload (override):** the button appears only while a stored upload is FAILED/interrupted, inside a red warning box with a required confirmation checkbox and a browser confirm. Each row then runs in its own transaction: good rows are saved, bad rows are skipped and listed (also shown on the page afterwards as "Last forced upload"). It cannot be repeated (status becomes DONE), so seats cannot be double-booked.
- **Discard** drops the stored file; nothing was saved by it.
- **Not tested** (see the testing note above). Things to try: upload with one bad course code (expect nothing saved, error list, force button), close the browser and reopen the page (error list still there), force (good rows saved, skipped rows listed, no second force possible), discard.
- Unchanged from the original code: created-by is the hardcoded `3809` on the registration rows these uploads create; the term is `findMaxTrmid()`.

## J. Phase 7 notes (faculty side labels, grade rollup, grade-mod labels)

- **Not tested yet; compiles only on your side.** No SQL migration needed for this phase.
- **Label rules (`OfferingLabelService`):** section-linked offering: ` - Section 2023: A, B` (several sections are joined, grouped by batch). Generic offering: nothing, unless the course has another active offering in the same term, then ` - General`. The instructor `(Name)` is added only where it is the only thing separating offerings (grade statistics breakdown). Never prints `null`. For a course with one generic offering (all legacy data) every screen looks exactly as before.
- **No duplicate rows:** none of the queries was changed to JOIN `termcoursesections`. Labels are fetched by one separate query per list that already aggregates in SQL (`STRING_AGG`, one row per `tcrid`) and are attached in Java. This covers `findFacultyCoursesInTerm` (entity query, unchanged), the four `GradeModRequestsRepository` queries (they now only also select `r.gmdTcrId`; the label is added in `GradeModificationService`), and the dashboard. `TermCoursesRepository.getCoursesForFacultyInTerm` has no Java caller, so it was not touched.
- **Where labels show:** faculty dashboard (current and previous terms), grade statistics dropdown and title, upload-course dropdown, past-courses JSON, registrations page header (plus a Section column per student: `findRegisteredStudentsByTcrid` gained a trailing section-name column), faculty pending/completed grade-mod lists and request details, dean and registrar pending lists (section only: the requesting faculty is already shown).
- **Course rollup (D5):** on `/faculty/grade-statistics`, when the selected course has 2+ active offerings in that term, a table shows each offering's grade counts and a Total. The total uses `Egcrstt1Repository.countGradesByCourseAndTerm`: `egcrstt1` joined to `termcourses` on `tcrid`, grouped by `(tcrcrsid, tcrtrmid, grade)`, only `tcrrowstate > 0` and `row_st > 0`. Note it counts ALL offerings of the course, including other faculty's sections; only counts are shown, no student data.
- **Unchanged on purpose (section 1.5 rule):** grade statistics and upload-course still read the hardcoded term 35, the dashboard term 51.
- **Not done:** `GradeModAdminSummaryDTO`/`GradeModSummaryDTO` still have no separate instructor column (instructor appears only in the grade statistics breakdown).
- **Tests to run:** a course with two offerings (A to X, B to Y): dashboard shows `Section 2023: A` / `B`; grade statistics shows breakdown and total; a grade-mod request for the offering shows the section in faculty and dean/registrar lists; an offering linked to two sections shows ONE row with `A, B`; a one-offering course looks as before; registrations page shows the Section column.
