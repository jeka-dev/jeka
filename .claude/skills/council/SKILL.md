---
name: council
description: Convenes a council of five AI reviewers with opposing viewpoints to settle a marketing question about JeKa. Use when the user hesitates between several messages, asks what to put forward on a landing page, what to publish now, or "can I say that?" (« est-ce que je peux dire ça ? »), and before submitting an announcement drafted by the community-manager agent for approval. Not for a simple text correction or a factual question. Argument - the question, or the text to review.
---

# JeKa marketing council

Current target audience: Java developers, not decision makers.

## 1. Frame the question

Write a short brief, identical for all members:

- the question, in one sentence;
- the text or the options to judge, word for word;
- the channel (landing page, GitHub Discussions, Foojay, Show HN, LinkedIn, Mastodon, other);
- the useful verifiable facts: README, documentation, benchmark results, with the path or URL of each.

Read the sources before writing the brief. Leave your own preference out: it would steer the opinions. If information that would change the answer is missing, ask for it. When running unattended, record it as an assumption and go on.

## 2. First round: independent opinions

Launch five subagents in parallel, in a single message. Each one gets the brief, its role below and the answer format. None sees the other opinions.

### The Maven developer
Ten years of Maven. Finds XML heavy, but values a predictable build, the plugin ecosystem and the support of their IDE. Looks for the reason not to switch. Asks: "What do I gain, concretely, on my project?"

### The Gradle developer
Tired of slow builds and of a DSL they half understand, but used to the cache and to incremental builds. Has already paid for one migration and doesn't want a second one for nothing. Asks: "How will it be different this time?"

### The credibility keeper
Checks every claim, one by one, against the sources. Classifies each as: proven (with the source), to qualify (with the rewording), or to remove. Rejects figures without a published method, superlatives, unfair comparisons with Maven or Gradle, and any adoption or user reference that is not established.

### The growth marketer
Looks for the angle that makes people want to try and share. Judges the differentiation, the timing, the channel and the call to action. Must propose at least one concrete hook. Tests in particular the "build tool for AI agents" angle, without favoring it by default.

### The hurried reader
Scrolls through a feed and grants three seconds. First reads only the title and the first sentence, then says what they understood, whether they go on, and the exact word where they drop out. Flags everything that sounds like advertising.

### Answer format (200 words maximum)

1. Verdict: one sentence.
2. Main reason.
3. What would change my mind.
4. Concrete change proposed, with the exact text.

Instruction to give to each: stay in your role, take a stand, don't try to be balanced.

## 3. Second round: anonymous review

Remove the role names and any obvious clue, shuffle the order and name the opinions A to E. Launch five new subagents in parallel, one per role, with the brief and the five opinions. Each answers in 120 words maximum:

- ranking of the opinions, from most to least useful;
- the most serious error or omission they spotted;
- their final position, and whether it changed.

Skip this round if the question is minor or if the five opinions already agree, and say so in the synthesis.

## 4. Synthesis

The main session writes it. Don't average: decide.

- A claim that the credibility keeper classifies as "to remove" does not appear in the recommended text, even if the four others like it. Only a verifiable source lifts this veto.
- A solid argument held by a single member can win over the majority.
- The members are the same model in different roles: their agreement is not evidence, and does not replace real feedback from developers.

Answer in the language of the question, with:

1. **Recommendation**: one or two sentences.
2. **Proposed text**: ready to use, in the language of the channel.
3. **Why**: the two or three decisive arguments.
4. **Remaining disagreement**: who is not convinced, and why.
5. **To check**: claims without sufficient evidence.

Show the full opinions only when asked.

## With the `community-manager` agent

Agents can't launch each other: the main session chains the two.

- First launch `community-manager`, which writes the drafts. Then give the council the draft, the channel and the sources.
- One council run per draft.
- Attach the proposed text, the remaining disagreement and the points to check to the approval request.
- Never publish on the council's opinion alone: the user's approval remains mandatory.
