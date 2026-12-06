---
name: sonar-cycle
description: Takes the open issues of JeKa's SonarCloud analysis, sorts the real bugs from the false positives, records the real ones in KNOWN_BUGS.md, has the security-auditor agent check the vulnerabilities and the known-bug-fixer agent fix the bugs, without stopping in between. Use to work through the SonarCloud backlog. Arguments (optional) - `types=<list>` among bugs, vulns, smells (default `bugs,vulns`; smells means blocker code smells only), `fix=<n>` the number of bugs to fix (default 3, 0 to only record them).
---

# Sonar cycle

You orchestrate four steps. The agents don't talk to each other: you pass each one what it needs, in its prompt, as they
start with no memory of this conversation. Follow `.claude/RULES.md` yourself for the steps you run.

Don't stop for a go between steps: the user chose to chain them. Stop only on an error that makes the next step pointless,
and report it.

Create a scratch directory for this run, `<run>`, and give each agent its own sub-directory of it.

Create a **reports directory** in the repo, `.claude/reports/<yyyy-mm-dd>-sonar-cycle/` (ignored by Git; add `-2`,
`-3`... if it exists). Every agent report of the cycle is kept there, as written: copy each one there as soon as you get it.
**Except** what concerns vulnerabilities: it stays in `SECURITY_AUDIT.md` (see step 3).

Don't rewrite what an agent found. Hand over its words, or the path of its report.

## The SonarCloud project

- Project key: **`dev.jeka.jeka-core`**, organization `jeka-dev`, on `https://sonarcloud.io`. It is the one CI analyses
  (`.github/workflows/push-master.yml`, from `core/`). Ignore `jeka-dev_jeka`: it was never analysed.
- The analysis covers `core/` only, on `master`. Its paths are relative to `core/` (component `dev.jeka.jeka-core:src/main/java/...`).
- The read API is public: no token. **Never** use a token, nor change anything in SonarCloud (mark an issue, change a
  setting): RULES.md forbids steps that need credentials for a remote service. The user does it, from your report.

## 1. Fetch

1. Check that the last analysis is on the up-to-date `origin/master` commit:
   `curl -s 'https://sonarcloud.io/api/project_analyses/search?project=dev.jeka.jeka-core&ps=1'` gives its `revision`.
   If it is older, note it: some issues may be fixed already, check each one on `origin/master`.
2. Fetch the open issues of the types asked, all pages (`p=1,2,...` until `total` is reached):
   ```shell
   curl -s 'https://sonarcloud.io/api/issues/search?componentKeys=dev.jeka.jeka-core&resolved=false&types=BUG&ps=500&p=1'
   ```
   `types=VULNERABILITY` for vulns, `types=CODE_SMELL&severities=BLOCKER` for smells.
3. Save the raw JSON of bugs and smells in the reports directory as `issues-<type>.json`. The vulnerabilities JSON goes to
   `<run>/vulns.json` only.

## 2. Triage the bugs (and smells)

Do it yourself, in a clone `<run>/triage/jeka` of up-to-date `origin/master`, reading the code at each issue
(`component` and `line`) and its callers. The rule's description: `https://sonarcloud.io/api/rules/show?key=<rule>&organization=jeka-dev`.

Skip the issues whose key is already in `KNOWN_BUGS.md` (see the Evidence format below): an earlier run handled them.

Give each issue one verdict:

- **Real**: the defect can happen with inputs JeKa can get. Say how, in one sentence.
- **False positive**: it can't happen. Say why, in one sentence (e.g. "`x` is checked non-null at line 40").
- **Not worth it**: real but harmless (e.g. a resource leaked in a test helper, a dead branch). Say why.
- **Already fixed** on `origin/master`.

Group the issues that are the same defect (same rule, same cause, nearby code) into one finding. Be strict: Sonar's
null-dereference rules (`S2259`, `S6416`...) raise many false alarms; when unsure, read more code rather than guess, and
say "unsure" rather than call it real.

Write the table to the reports directory as `triage.md`: issue key, rule, `file:line`, severity, verdict, reason.

## 3. Vulnerabilities

If vulns were asked and there are some, launch the `security-auditor` agent, in the foreground. Its prompt gives:
- "Audit only these SonarCloud findings, one by one: are they exploitable, how, and the fix. Record them in
  `SECURITY_AUDIT.md` as your file says, with the Sonar issue key." and the path `<run>/vulns.json`;
- "The SonarCloud project is public, so the issues themselves are already visible; your verdicts and exploits are not:
  keep them private.";
- its scratch directory, `<run>/security`;
- "End your report with the parts required by `.claude/RULES.md`."

Don't copy its report to the reports directory, nor its findings to `KNOWN_BUGS.md`, a commit or a PR. In the final
report, give only the `SEC-` ids it created and its count of exploitable findings. Fixing them is the user's decision.

## 4. Record the bugs

For the **Real** findings, write an entry each, in the format at the top of `KNOWN_BUGS.md`, in the section of the code
concerned, with:
- **Evidence**: `*from source, SonarCloud <rule> (<issue key>, ...)*`. The keys let later runs skip them.

Then, as `/sample-cycle` does:

1. Read `KNOWN_BUGS.md` on up-to-date `origin/master`. A bug already listed: add the Sonar keys to its entry instead of a new one.
2. If nothing is left to add or change, skip to step 5.
3. Otherwise, in a clone `<run>/bugs/jeka`, on a branch `known-bugs/sonar-<yyyy-mm-dd>`:
   - add the entries, update those already there, and update the "updated on" line of `KNOWN_BUGS.md`;
   - commit: `Add the known bugs found by the SonarCloud analysis`;
   - push, open a PR and merge it, as the "Merging" part of `.claude/RULES.md` says.

Note the titles of the entries added, and whether the PR was merged.

## 5. Fix

If `fix` is not 0, entries were added and the PR was merged, launch the `known-bug-fixer` agent, in the foreground. Its
prompt gives:
- "Take the entries among these, ranked by your rules, up to <fix>: <titles of the new entries>";
- "These come from SonarCloud: check in the PR's SonarCloud check that the issue is gone and no new one appears.";
- the base: up-to-date `origin/master`, which now holds these entries;
- the path of `triage.md` in the reports directory;
- its scratch directory, `<run>/fix`;
- "End your report with the parts required by `.claude/RULES.md`."

Write its whole report to the reports directory as `fixer.md`.

If the PR of step 4 was left open, don't run the fixer, and say so in the report.

## Final report

1. **Analysis**: commit analysed, and whether it was `origin/master`. Counts fetched per type.
2. **Triage**: counts per verdict. The **False positive** and **Not worth it** issues, as a list of links
   `https://sonarcloud.io/project/issues?id=dev.jeka.jeka-core&open=<issue key>` with the one-sentence reason, for the
   user to mark in SonarCloud ("False positive" / "Accept").
3. **Bugs recorded**: entries added and updated, the PR and whether it was merged.
4. **Vulnerabilities**: `SEC-` ids and the exploitable count only.
5. **Fixes**: per bug, status, PR, merged or left open and why. Entries left for a later run.
6. **Decisions needed** and **PRs left open**, from all the steps, in one list.
7. The other items to hand over that nobody handled.
8. Scratch directories kept, if any. Delete `<run>/vulns.json` and `<run>/security` unless the auditor needs them.
9. The path of the reports directory.

Keep the reports directory: only the user deletes it.

End with `KNOWN_BUGS.md: <what changed>`.
