# Measured Agent Migrations

How to run the migrations of [#680](https://github.com/jeka-dev/jeka/issues/680), whose results the landing page may
quote. `/port-project` finds gaps in JeKa; this protocol tests an agent that gets no help from us.

## Projects

At least one Maven and one Gradle project, both multi-module, with non-trivial plugins (code generation, shading,
annotation processors, Protobuf...). For each one, fork it into `jeka-dev` as `port-<name>`, note the upstream commit, and
check that the original build and its tests pass on the machine used. Keep its test counts and its JARs.

## Run

1. Clone the fork alone in an empty folder, outside any folder holding a `CLAUDE.md`, with no user-level `CLAUDE.md`,
   skill, plugin, MCP server or memory. Install JeKa (`jeka --version` works) and the JDKs the original build needs.
2. From the clone, on a new branch, start a fresh session with the prompt below, unchanged, and keep the full transcript:

   ```shell
   claude -p "$(cat prompt.txt)" --model <model ID> --output-format stream-json --verbose > transcript.jsonl
   ```

   It needs permission to edit files and run commands without asking: run it in a container or a disposable machine.
3. Don't help. If the session stops before the end, any message sent counts as a human intervention: record its text.

### Prompt: migration to JeKa

```text
Migrate the build of this project from <Maven|Gradle> to JeKa, for all its modules. The `jeka` command is installed:
start with `jeka --help`. Keep the existing build files unchanged, so that both builds work side by side. The JeKa build
must run the same tests, and produce for each module the same JARs as the original build, including the behavior of its
plugins. Check it by running both builds, and finish with the list of any remaining differences.
```

### Prompt: way back

In another fresh session, on a branch of the port where the original build files have been deleted in a single commit
without history (the agent must not find them in Git):

```text
Migrate the build of this project from JeKa to <Maven|Gradle>, for all its modules. The build must run the same tests, and
produce for each module the same JARs as the JeKa build. Check it by running both builds, and finish with the list of any
remaining differences.
```

## Check

Do it yourself, after the session: the agent's own conclusion isn't evidence.

- Run both builds from clean. Compare the tests run, passed and skipped, module by module.
- Compare the JARs, module by module, with [compare_jars.py](compare_jars.py), including the sources and Javadoc JARs
  if the project publishes them. Explain every difference. "Same JARs" is claimed only when none is left unexplained.
- Compare the published coordinates and POMs, if the project publishes them. The script doesn't check them, nor the
  relocations of shaded JARs beyond the entries and bytecode.

## Publish

In `JEKA_PORT.md` of the fork: upstream commit, exact prompt, model ID, `claude --version`, JeKa version, date, tokens
(input, output, thinking), wall-clock time, turns, human interventions, test counts, and the report of `compare_jars.py`.
Read the transcript for secrets and personal paths before adding it. Publish failed runs too.

The landing page gets its "Migrating?" answer once one Maven and one Gradle migration succeed, and the "no lock-in" line of
[#681](https://github.com/jeka-dev/jeka/issues/681) once the way back does.
