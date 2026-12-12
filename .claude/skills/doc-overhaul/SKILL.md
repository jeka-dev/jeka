---
name: doc-overhaul
description: Overhauls one section of the JeKa documentation (Get started, Tutorials, How-to guides, Concepts, Reference, or a list of pages) - doc-architect plans its structure, the user approves, doc-writer rewrites it following .claude/DOC_STYLE.md, then the naive agent tests it as a newcomer and doc-writer fixes what it found. Use to rewrite a section, not to fix a single page (use /doc-cycle). Argument - the section or pages to overhaul.
---

# Doc overhaul

You orchestrate the agents on one section of the docs. They don't talk to each other: you pass each one what it needs,
in its prompt, as they start with no memory of this conversation. Follow `.claude/RULES.md` yourself for the steps you
run. The conventions every page follows are in `.claude/DOC_STYLE.md`; give its path to each agent.

The result is **uncommitted changes in the user's checkout** (`docs/`, `mkdocs.yml`, `llms.txt`, plugin READMEs,
`@JkDoc`, `KNOWN_BUGS.md`), for the user to review. Don't commit them.

## 0. Prepare

1. Resolve the argument to a list of pages, from the `mkdocs.yml` nav. If it names no section or page, ask which one.
2. Run `git status` on `docs/`, `mkdocs.yml`, `llms.txt` and `KNOWN_BUGS.md`. If the user has uncommitted changes there,
   say so in the final report: doc-writer will edit the same files.
3. Check that the local build exists: `core/jeka-output/distrib/bin/jeka`. If not, stop and ask the user to bootstrap it
   (`CLAUDE.md`): don't build it yourself.
4. Create a scratch directory for this run, `<run>`, and a reports directory,
   `.claude/reports/<yyyy-mm-dd>-doc-overhaul-<section>/` (ignored by Git). Copy each agent report there as soon as it
   is written: `plan.md`, `writer-1.md`, `naive-<n>.md`, `writer-2.md`.

## 1. Plan

Launch one `doc-architect` agent. Its prompt gives:
- the pages of the section, and `.claude/DOC_STYLE.md` to follow: one kind of content per page, page opening,
  vocabulary;
- the mission: a plan for this section only, in the format of its file, restricted to items 1 (assessment), 2 (the
  pages of the section, and their `##` sections), 3 (mapping: content kept, moved to another page, split, removed) and
  6 (tasks for doc-writer). No theme or visual change;
- that the paths of `reference/kbeans-*.md` and `reference/api-*.md` never change, and that a moved page gets a
  redirect in `mkdocs.yml`;
- "Write the plan to `<run>/plan.md` and stop: don't modify any file."

Show the plan to the user, and **wait for their approval**. Apply the changes they ask to the plan yourself, in the
reports directory copy.

## 2. Rewrite

Launch **one** `doc-writer` agent, in the foreground. Its prompt gives:
- the path of the approved plan, to follow;
- `.claude/DOC_STYLE.md`;
- that every example must be run before it is written, with the local build and `JEKA_USER_HOME=<run>/home`, in
  `<run>/writer`, and that it reports the examples it could not run;
- to regenerate `llms.txt` with `python .github/llms/generate.py`, and to pass `zensical build --strict`;
- "End your report with the parts required by `.claude/RULES.md`."

Copy its report as `writer-1.md`.

## 3. Test

Generate the docs as users see them: from the repo root, `jeka build: enrichMkDocs`, with the local build on PATH and
`JEKA_USER_HOME=<run>/home`.

Write one scenario per tutorial of the section, and one per group of 3 to 5 how-to or reference pages ("follow
how-to/tests.md and how-to/publish.md on a new project"). Run each with
`.claude/skills/doc-cycle/run-naive.sh <run>/naive-<n> "<scenario>"`, in the background and in parallel: never as a
sub-agent, which would see `CLAUDE.md` and the memory. Copy each `<run>/naive-<n>/report.md` as `naive-<n>.md`.

Sort the findings as `/doc-cycle` step 2 does: skip duplicates; record JeKa bugs in `KNOWN_BUGS.md`; keep code fixes
and decisions for the final report.

## 4. Fix

If doc findings remain, launch one `doc-writer` agent with the paths of the naive reports, the findings to skip and why,
and the bugs added to `KNOWN_BUGS.md`. Copy its report as `writer-2.md`. Don't run a second test round: `/doc-cycle`
does that on the pages the user picks.

## Final report

1. The pages of the section after the overhaul: added, moved (with their redirect), split, removed.
2. Per naive scenario: outcome (completed, with workarounds, blocked), and the findings fixed.
3. **Remaining**: findings not fixed, examples not run, with the reason.
4. **Code fixes and decisions** handed over by the agents.
5. The uncommitted changes the user had in these files before, if any, and the path of the reports directory.

Delete the run directories unless the user may need them. End with `KNOWN_BUGS.md: <what changed>`.
