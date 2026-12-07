package waitlist;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Focused concurrency tests: many threads hit one offering at once, released together by a
 * latch. They show the lock preserves the invariants under contention; they cannot prove the
 * absence of every race.
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class ConcurrencyTest {

    LearnerDirectory directory;
    CourseOffering offering;
    List<String> ids;

    @BeforeEach
    void setUp() {
        directory = new LearnerDirectory();
        ids = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            String id = String.format("L%03d", i);
            ids.add(id);
            directory.put(id, Set.of("CS101"));
        }
        offering = new CourseOffering("CS201", 5, directory, Set.of("CS101"));
    }

    /** Runs every task on its own virtual thread, all released at the same instant. */
    static List<Result> runConcurrently(List<Supplier<Result>> tasks) throws Exception {
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch go = new CountDownLatch(1);
        // ExecutorService is AutoCloseable since Java 19; close() waits for submitted tasks.
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Result>> futures = new ArrayList<>();
            for (Supplier<Result> task : tasks) {
                Callable<Result> c = () -> {
                    ready.countDown();
                    go.await();
                    return task.get();
                };
                futures.add(pool.submit(c));
            }
            ready.await();
            go.countDown();
            List<Result> results = new ArrayList<>();
            for (Future<Result> f : futures) {
                results.add(f.get(30, TimeUnit.SECONDS)); // rethrows worker failures
            }
            return results;
        }
    }

    static long count(List<Result> results, Outcome outcome) {
        return results.stream().filter(r -> r.outcome() == outcome).count();
    }

    @RepeatedTest(5)
    void simultaneousEnrollsNeverOversubscribe() throws Exception {
        List<Supplier<Result>> tasks = new ArrayList<>();
        for (String id : ids) {
            tasks.add(() -> offering.enroll(id));
        }
        List<Result> results = runConcurrently(tasks);

        assertEquals(5, count(results, Outcome.ENROLLED));
        assertEquals(55, count(results, Outcome.WAITLISTED));
        Snapshot s = offering.snapshot();
        assertEquals(5, s.enrolled().size());
        Set<String> everyone = new HashSet<>(s.enrolled());
        everyone.addAll(s.waitlist());
        assertEquals(60, everyone.size());
        // Waitlist positions reported to callers are unique and exactly 1..55.
        List<Integer> positions = results.stream()
                .filter(r -> r.outcome() == Outcome.WAITLISTED)
                .map(r -> Integer.parseInt(r.message().substring(r.message().lastIndexOf(' ') + 1)))
                .sorted()
                .toList();
        List<Integer> expected = new ArrayList<>();
        for (int i = 1; i <= 55; i++) {
            expected.add(i);
        }
        assertEquals(expected, positions);
        offering.checkInvariants();
    }

    @RepeatedTest(5)
    void sameLearnerManySimultaneousRequestsCreatesOneRecord() throws Exception {
        for (String id : ids.subList(0, 5)) {
            offering.enroll(id); // fill the course so the request lands on the waitlist
        }
        List<Supplier<Result>> tasks = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            tasks.add(() -> offering.enroll("L059"));
        }
        List<Result> results = runConcurrently(tasks);

        assertEquals(1, count(results, Outcome.WAITLISTED));
        assertEquals(39, count(results, Outcome.ALREADY_WAITLISTED));
        assertEquals(List.of("L059"), offering.snapshot().waitlist());
        offering.checkInvariants();
    }

    @RepeatedTest(5)
    void sameLearnerManySimultaneousDropsPromotesOnce() throws Exception {
        for (String id : ids.subList(0, 8)) {
            offering.enroll(id);
        }
        List<Supplier<Result>> tasks = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            tasks.add(() -> offering.drop("L000"));
        }
        List<Result> results = runConcurrently(tasks);

        List<Result> dropped = results.stream().filter(r -> r.outcome() == Outcome.DROPPED).toList();
        assertEquals(1, dropped.size());
        assertEquals(List.of("L005"), dropped.get(0).promoted());
        assertEquals(39, count(results, Outcome.NOT_REGISTERED));
        assertEquals(List.of("L006", "L007"), offering.snapshot().waitlist());
        offering.checkInvariants();
    }

    @Test
    void mixedEnrollAndDropStormPreservesInvariants() throws Exception {
        Random rng = new Random(1234);
        List<Supplier<Result>> tasks = new ArrayList<>();
        for (int i = 0; i < 400; i++) {
            String id = ids.get(rng.nextInt(20));
            tasks.add(rng.nextBoolean() ? () -> offering.enroll(id) : () -> offering.drop(id));
        }
        for (int round = 0; round < 5; round++) {
            runConcurrently(tasks);
            offering.checkInvariants();
        }
        Snapshot s = offering.snapshot();
        Set<String> unique = new HashSet<>(s.enrolled());
        unique.addAll(s.waitlist());
        assertEquals(s.enrolled().size() + s.waitlist().size(), unique.size());
    }
}
