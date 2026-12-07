# Design: Course Waitlist (single offering)

## Context
No starter project was supplied (the workspace held only the assessment PDF), so this uses the
fallback the brief allows: a small Java 21 service with an in-memory store, a thin CLI, and JUnit 5
tests, built with Maven. JUnit is the only dependency, and it is used for tests only. A first
version was written in Python and then ported to Java at the candidate's request. The design,
policy, and test cases did not change.

## Service boundary
One `CourseOffering` object owns all enrollment state for **one** offering. Learner eligibility
comes from a `LearnerDirectory` (a stand-in for a transcript/learner system), which is injected into
the offering. The offering reads it but never writes to it.

```
caller / CLI ──► CourseOffering.enroll(id) / drop(id) / snapshot()
                       │ reads (completed courses)
                       ▼
                 LearnerDirectory
```

The following are out of scope: catalog, multiple offerings or terms, identity, payments, persistence, and UI.

## API
| Operation | Returns `Result.outcome` | State change |
|---|---|---|
| `enroll(id)` | `ENROLLED` | takes a free seat |
| | `WAITLISTED` | appended to the waitlist tail (message gives the position) |
| | `ALREADY_ENROLLED`, `ALREADY_WAITLISTED` | none (idempotent; the waitlist position is kept) |
| | `PREREQUISITE_NOT_MET` (message lists the missing courses), `UNKNOWN_LEARNER` | none |
| `drop(id)` | `DROPPED` (+ `promoted`, `removedIneligible`) | frees a seat, then runs promotion |
| | `LEFT_WAITLIST` | removes the waitlist entry; no promotion |
| | `NOT_REGISTERED` (repeat drop, never registered, unknown) | none |
| both | `INVALID_REQUEST` (null, blank, or whitespace-padded id) | none |

Callers branch on the `Outcome` enum, never on the message text. Bad requests return a `Result`
instead of throwing. Only an invalid *configuration* (capacity < 1, blank offering id, null
directory) throws `IllegalArgumentException` at construction. `Result` and `Snapshot` are records,
and their lists are immutable.

`Result.changedState()` is true only for `ENROLLED`, `WAITLISTED`, `DROPPED`, and `LEFT_WAITLIST`.

## Data
- `enrolled`: a `LinkedHashSet<String>`.
- `waitlist`: a `LinkedHashSet<String>` used as a FIFO set. Iteration order is arrival order, and it
  gives O(1) membership checks, removal from the head (through its iterator), and removal from the
  middle (when a learner leaves the waitlist).

## Invariants (checked by `checkInvariants()` after every test)
1. `len(enrolled) <= capacity`.
2. No learner is both enrolled and waitlisted, and there are no duplicates in either collection.
3. **Work-conserving:** if a seat is free, the waitlist is empty. As a result, a direct `enroll` that
   finds a free seat never jumps ahead of a waiting learner.
4. Every learner on the waitlist was eligible when they joined it.

## Assumptions and policy
- **Prerequisite rule:** a learner is eligible iff they exist in the directory and their completed
  courses include *every* code in the offering's `prerequisites`. An empty set means any known
  learner is eligible. There are no grades, co-requisites, or overrides.
- **Ineligible at request time:** rejected with `PREREQUISITE_NOT_MET`. The learner is never
  waitlisted, whether or not seats are free.
- **Ineligible when reaching the head of the queue** (their record changed, or they were removed
  from the directory, while waiting): **skip and remove.** The learner is taken off the waitlist,
  reported in `Result.removedIneligible()`, and the next learner in FIFO order is considered. This
  repeats until the free seats are filled or the queue is empty. A removed learner must call
  `enroll` again; if eligible, they go to the back of the queue.
  - Why not retain them? Keeping an ineligible learner at the head either blocks everyone behind
    them or requires "skip but keep" bookkeeping that lets them later jump the queue. Skip-and-remove
    keeps invariant 4 true and makes promotion a single pass.
  - Eligibility is re-checked **only at promotion time**. A learner who loses and then regains
    eligibility before a seat opens is promoted normally.
- **Duplicates** are checked before eligibility. A repeat `enroll` from an enrolled learner returns
  `ALREADY_ENROLLED` even if their prerequisites have since been revoked. Revoking an existing
  enrollment is out of scope.
- **Drop from the waitlist** is supported (`LEFT_WAITLIST`) because it is the only way to leave the
  queue. It never triggers promotion.

## Concurrency
Each offering has one `ReentrantLock`. The whole check-then-act sequence of `enroll` (duplicate
check, eligibility check, capacity check, insert) runs under it, and so does the whole of `drop` plus
promotion. `snapshot()` and `checkInvariants()` take the lock too, so they always see a consistent
state. `LearnerDirectory` is backed by a `ConcurrentHashMap` of immutable sets and is read inside
the offering's lock. It never calls back into the offering, so there is no deadlock risk.

The design is "one serialisation point per offering". With a real database, the equivalent is
`SELECT … FOR UPDATE` on the offering row (or SERIALIZABLE isolation), plus unique constraints on
`(offering, learner)` for enrollments and waitlist entries.

## Tradeoffs
- In-memory only: all state is lost when the JVM exits. This is acceptable per the brief and keeps the focus
  on queue correctness.
- A single coarse lock is simple and correct. Throughput per offering is not a concern at this scope.
- `ALREADY_WAITLISTED` computes the position in O(n). That is fine for realistic waitlist sizes.
