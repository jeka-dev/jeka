# Documentation Style Guide

Conventions for the pages of `docs/`. The `doc-writer` agent follows them, and so does anyone writing a page.
They come from issue #554: docs that work for human readers and for AI agents.

## One page, one kind of content

The nav has four kinds of pages ([Diátaxis](https://diataxis.fr/)). A page holds one of them only.

| Kind | Folder | Answers | Contains | Never contains |
|---|---|---|---|---|
| Tutorial | `tutorials/` | "Teach me" | One path from zero, each step checked by its output | Variants, options, explanations longer than 2 lines |
| How-to guide | `how-to/` | "How do I …?" | One task per `##` section, the shortest working recipe | Concepts (link to them), a tour of features |
| Concepts | `concepts/` | "How does it work, why?" | Mechanisms, order of operations, diagrams | Step-by-step recipes |
| Reference | `reference/` | "What exactly is X?" | Complete lists: options, properties, fields, API | Tutorials, opinions |

Get started pages (`index.md`, `installation.md`, `quick-start.md`, `comparison.md`) route the reader to the others.

When a page needs content of another kind, it links to it. Don't copy it: one fact lives on one page.

## Page opening

Every page starts with:

1. Front matter with a one-line `description`, quoted (it feeds the page summary and `llms.txt`):
   ```markdown
   ---
   description: "Run tests in parallel, in several JVMs or with JUnit Jupiter, and retry flaky tests."
   ---
   ```
2. A `# Title`, in Title Case, the same as the nav entry.
3. A summary of 1 or 2 lines: what the page gives, and where to go for what it doesn't cover.

## Examples

- Complete and copyable as is: every import, every file name (`title="jeka-src/Build.java"`), real KBean, field and
  property names, checked in the source.
- Show the output when it tells the reader the step worked (`ALL TESTS PASSED`, `Hello JeKa !`).
- Prefer properties (`jeka.properties`) when they are enough; show Java (`jeka-src/`) when it adds something.
- Use a concrete version (`0.11.79`) rather than a placeholder, unless the reader must choose it.
- Run new examples before publishing them, with a JeKa build as `.claude/RULES.md` says.

## Vocabulary

One name per concept. Use these, and only these.

| Use | Not | Meaning |
|---|---|---|
| KBean | bean, plugin class | A class extending `KBean`; its public void methods are commands, its public fields are settings |
| method | task, goal, action | A command of a KBean, as in `project: pack` |
| field | parameter, option | A setting of a KBean, as in `pack.jarType=FAT` |
| option | flag | A `jeka` command-line option, as in `--clean` |
| property | variable, setting | A `key=value` of `jeka.properties`, `-D`, the environment or `global.properties` |
| runbase | base dir, workspace | A directory JeKa runs in (`jeka.properties` or `jeka-src`); "base directory" is its path |
| child base | sub-project, module dir | A runbase declared in `_jeka.child-bases`. "Module" is fine for the Maven sense |
| project mode | Maven mode | Building with the `project` KBean (`src/main/java`) |
| jeka-src mode | codebase mode, script mode | Building with the `jekasrc` KBean (all code in `jeka-src`) |
| `jeka-src` | script folder, build dir | The folder of Java code JeKa compiles before running |
| plugin | extension | A jar of KBeans added to the classpath |
| Build Library | API, core API | The public `Jk*` classes of `dev.jeka.core.api` |
| default KBean | main KBean | The KBean of methods and fields given without a KBean prefix |

## Writing

- Plain, direct English. Short sentences. No marketing words ("powerful", "seamless", "next-gen").
- Address the reader as "you". Present tense.
- Lead with what the reader wants to do, then show it.
- For Maven and Gradle users, one "as `mvn verify`" note beats a paragraph.
- Admonitions (`!!! note`, `!!! tip`, `!!! warning`) only for what a reader would otherwise get wrong.
- Relative links between pages (`../reference/kbeans-project.md`); links to code use `blob/master/core/src/main/java/...`.

## Paths that don't move

`reference/kbeans-*.md` and `reference/api-*.md`: `@JkDoc` links, `--doc` output, `MkDocsEnricher` and the scaffolded
`AGENTS.md` point to them. When moving any other page, add its old path to `redirects` in `mkdocs.yml`.
