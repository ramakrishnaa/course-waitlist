# AI prompt and use record

**Tool:** Claude Code (model: Claude Opus 5.5), running in VS Code.
**Data shared with the AI:** the assessment PDF and this workspace. No credentials, secrets, or
personal data were included in any prompt. The learner ids in the tests are synthetic.

## How much the AI did
The AI drafted the whole implementation: the code, tests, design spec, and these documents. The
record below covers what it produced, the alternatives it weighed, what it changed or rejected
during its own review, and the checks it ran. **The candidate's own review is recorded in the last
section, which the candidate fills in.** The assessment asks for independent human review. The
AI's self-checks below do not replace it.

## Prompts (verbatim, in order)

### Prompt 1
> Please implement

The only other context was `Course-Registration-AI-Assisted-Assessment.pdf` in the workspace.

**AI response summary:** there was no starter project, so the AI chose the fallback the brief
allows: an in-memory service plus a CLI. It picked Python first because no language was specified
and Python was installed. It broke the work into these steps: data types and outcomes → service
with an explicit policy → CLI → tests grouped by the acceptance criteria → concurrency tests →
mutation checks → docs. The design decisions are in the table below.

### Prompts 2–4
> it has to implement in python
>
> does it require python
>
> why you used python for this problem

**AI response summary:** the AI confirmed the code was already Python and that it needs Python 3.10
or later. It explained the choice: no starter project or language constraint, Python already
installed, and the standard library covers locking, queues, tests, and the CLI. It noted the GIL
tradeoff for concurrency testing.

### Prompt 5
> Please use java

**AI response summary:** the AI checked the toolchain (JDK 18.0.2.1, Maven 3.8.3, JUnit 5 in the
local Maven cache). It ported the design one-to-one to a Maven project targeting Java 17: records
for `Result` and `Snapshot`, `ReentrantLock`, `LinkedHashSet` as the FIFO set, and JUnit 5 with
`@Nested` groups per acceptance criterion. It re-ran all verification against the Java code, then
removed the Python files so only one implementation is submitted.

## Design decisions proposed by the AI (all accepted into the code)

| Decision | Alternatives considered | Informed |
|---|---|---|
| Ineligible at the head of the queue → **skip and remove** | Retain at the head (blocks the queue); skip but keep (lets the learner jump the queue later) | `CourseOffering.promoteLocked`, DESIGN.md |
| Reject ineligible learners at request time (never waitlist them) | Waitlist anyone and filter at promotion | `enroll` |
| Return an `Outcome` enum for bad requests instead of throwing | Exceptions | `Outcome`, `Result` |
| Duplicate checks run before the eligibility check (idempotent repeats) | Eligibility first | `enroll`, `duplicateIsIdempotentEvenIfPrereqLaterRevoked` |
| Support `drop` for waitlisted learners (`LEFT_WAITLIST`) | `NOT_REGISTERED` | `drop` |
| One lock per offering covering each whole operation | Finer-grained locks; lock-free | `CourseOffering` |
| Work-conserving invariant (a free seat implies an empty waitlist) | – | `checkInvariants` |

## Edits and rejections during the AI's own review
- *Edited (Python version, carried into Java):* the first draft of `enroll` read the learner
  directory three times. It was refactored to a single read, which also removes a window where the
  record could change between reads.
- *Edited (Java build):* Maven could not resolve the default plugin versions or the JUnit 5.10
  launcher offline. The AI pinned every plugin version in `pom.xml` and moved to JUnit 5.12.2.
  Pinned plugin versions also make builds reproducible.
- *Rejected (invalid verification):* the first Java "LIFO promotion" mutant used `List.reversed()`,
  which only exists in Java 21+. It was "killed" by a compile error, which proves nothing about the
  tests. The AI replaced it with valid Java 17 code that compiles and is caught by 7 failing tests.
- *Investigated:* the Surefire report showed `Tests run: 0` for the top-level `CourseOfferingTest`
  class. The XML reports confirmed that its one test (`resultListsAreImmutable`) ran and passed;
  Surefire files it under a nested class's report.
- *Rejected (scope):* audit log, notifications, offer/accept windows, and configurable policy.
  These are listed as follow-ups in the README.

## Verification evidence (Java; reproduce with `mvn test`)

1. **Full suite:** `mvn test` → `Tests run: 52, Failures: 0, Errors: 0, Skipped: 0`, BUILD SUCCESS.
2. **Mutation check.** One fault was injected into `CourseOffering.java` at a time, `mvn -o test`
   was run, and the original file was restored. Every mutant must fail the build:

   | Mutant | Result |
   |---|---|
   | LIFO instead of FIFO promotion | killed (7 failures) |
   | Retain ineligible learner instead of skipping | killed |
   | Remove the duplicate-enrolled check | killed |
   | Skip the eligibility re-check at promotion | killed |
   | Off-by-one capacity check (`<=`) | killed |
   | No promotion on drop | killed |
   | Accept whitespace-padded ids | killed (2 failures) |
   | **Remove the lock** (all `lock()`/`unlock()` calls) | killed: `ConcurrencyTest` had 4 failures and 3 errors |

   After the run, the restored original passed 52 out of 52.
3. **CLI smoke run** with the packaged jar (scripted session; also asserted in `CliTest`). A
   revoked learner was removed at promotion, the next learner was promoted, a repeat drop returned
   `not_registered`, and `--capacity 0` exited with code 2 and a usage message. The output matched
   the earlier Python version line for line.

The mutation script was throwaway and is not part of the deliverable.

## Candidate review (to be completed by the candidate)
- [ ] Read `CourseOffering.java` and confirm the promotion loop and lock scope.
- [ ] Agree with or change the skip-and-remove policy. If changed, update DESIGN.md and the tests.
- [ ] Re-run `mvn test` and record the output here.
- Notes on what was accepted, edited, or rejected after human review:
  - …
