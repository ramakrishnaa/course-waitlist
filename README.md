# Course Waitlist: enrollment, drop, and FIFO promotion for one offering

A minimal in-memory Java service and CLI. JUnit 5 is the only dependency, and it is used for tests
only. See [DESIGN.md](DESIGN.md) for the API, invariants, and waitlist policy. See
[AI_USAGE.md](AI_USAGE.md) for the record of AI use and verification.

**Policy in one line:** you need every prerequisite to enroll or join the waitlist. If you no
longer qualify when a seat opens for you, you are removed from the waitlist and the next learner
in line gets the seat.

## Layout
```
pom.xml
src/main/java/waitlist/
  CourseOffering.java     enroll / drop / promotion (the core logic)
  LearnerDirectory.java   in-memory learner -> completed-courses store
  Outcome.java            result codes
  Result.java, Snapshot.java   immutable result and state records
  Cli.java                stdin-driven CLI (jar main class)
src/test/java/waitlist/
  CourseOfferingTest.java behaviour: capacity, duplicates, FIFO, prerequisites, invalid/repeat drops
  ConcurrencyTest.java    threaded contention tests
  CliTest.java            scripted CLI session and argument errors
```

## Setup
Requires **JDK 21 or later** (developed on JDK 21.0.13) and **Maven 3.8 or later** (developed on
3.8.3). The first build downloads JUnit and the Maven plugins from Maven Central.

## Run the tests
From the repository root:
```
mvn test
```
Expected result: `Tests run: 52, Failures: 0, Errors: 0, Skipped: 0` and `BUILD SUCCESS`.

## Run the CLI
```
mvn package -DskipTests
java -jar target/course-waitlist-1.0.0.jar --capacity 2 --prereq CS101 \
  --learner alice:CS101 --learner bob:CS101 --learner carol:CS101 --learner dave
```
Then type commands: `enroll <id>`, `drop <id>`, `grant <id> <COURSE>`, `revoke <id> <COURSE>`,
`show`, `quit`. You can also pipe a script into it:
```
printf 'enroll alice\nenroll bob\nenroll carol\nrevoke carol CS101\ndrop alice\nshow\n' | java -jar target/course-waitlist-1.0.0.jar --capacity 2 --prereq CS101 --learner alice:CS101 --learner bob:CS101 --learner carol:CS101
```

## Limitations and follow-up risks
- **No persistence.** State lives in one JVM. Running more than one instance, or restarting, would
  lose or split the state. A real deployment needs DB row locks or serializable transactions and
  unique constraints (see DESIGN.md, Concurrency).
- **Concurrency tests show the lock works but are not a proof.** They are stress tests. With the
  lock removed they fail (see AI_USAGE.md), but passing does not rule out every interleaving. A tool
  such as jcstress would give stronger evidence.
- **Eligibility is checked only at request time and at promotion.** If an enrolled learner loses a
  prerequisite, nothing happens. A learner who becomes ineligible while waiting stays on the
  waitlist until they reach the head.
- **Silent removal.** Learners skipped at promotion are returned in `removedIneligible`, but nothing
  notifies them. A real system needs a notification step and probably an audit log.
- **Promotion is automatic.** There is no "offer and accept within N hours" step.
- **Simple prerequisite model.** It only checks that the required course codes are present. There
  are no minimum grades, co-requisites, instructor overrides, or capacity changes after creation.
- **Learner ids are opaque strings.** Ids with leading or trailing whitespace are rejected rather
  than normalised, and case matters (`Alice` ≠ `alice`).
