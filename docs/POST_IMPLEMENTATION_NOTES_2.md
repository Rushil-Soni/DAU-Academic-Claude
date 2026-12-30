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
