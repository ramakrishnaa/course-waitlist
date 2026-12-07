package waitlist;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.SequencedSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Enrollment, drop, and FIFO waitlist promotion for ONE course offering.
 *
 * <p>Policy (see DESIGN.md):
 * <ul>
 *   <li>Prerequisite rule: a learner is eligible iff they are known to the directory and have
 *       completed every course code in {@code prerequisites}.</li>
 *   <li>Ineligible learners are rejected at request time and never join the waitlist.</li>
 *   <li>Eligibility is re-checked when a learner reaches the head of the waitlist and a seat is
 *       open. A learner no longer eligible then is SKIPPED AND REMOVED (reported in
 *       {@link Result#removedIneligible()}); the next learner in FIFO order is considered.</li>
 *   <li>Every mutating operation runs under one per-offering lock, so check-then-act sequences
 *       (capacity check then enroll, drop then promote) are atomic.</li>
 * </ul>
 */
public final class CourseOffering {

    private final String offeringId;
    private final int capacity;
    private final Set<String> prerequisites;
    private final LearnerDirectory directory;
    private final ReentrantLock lock = new ReentrantLock();

    // SequencedSet backed by LinkedHashSet: insertion order (FIFO for the waitlist),
    // O(1) contains/remove, and O(1) removeFirst() for the waitlist head.
    private final SequencedSet<String> enrolled = new LinkedHashSet<>();
    private final SequencedSet<String> waitlist = new LinkedHashSet<>();

    public CourseOffering(String offeringId, int capacity, LearnerDirectory directory,
                          Collection<String> prerequisites) {
        if (offeringId == null || offeringId.isBlank()) {
            throw new IllegalArgumentException("offeringId must be a non-empty string");
        }
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be a positive integer");
        }
        if (directory == null) {
            throw new IllegalArgumentException("directory is required");
        }
        this.offeringId = offeringId;
        this.capacity = capacity;
        this.directory = directory;
        this.prerequisites = Set.copyOf(prerequisites);
    }

    public CourseOffering(String offeringId, int capacity, LearnerDirectory directory) {
        this(offeringId, capacity, directory, List.of());
    }

    // ------------------------------------------------------------------ queries

    public boolean isEligible(String learnerId) {
        return directory.completedCourses(learnerId)
                .map(done -> done.containsAll(prerequisites))
                .orElse(false);
    }

    public Snapshot snapshot() {
        lock.lock();
        try {
            return new Snapshot(offeringId, capacity, new ArrayList<>(enrolled), new ArrayList<>(waitlist));
        } finally {
            lock.unlock();
        }
    }

    /** Throws IllegalStateException if internal state is inconsistent. Used by tests. */
    public void checkInvariants() {
        lock.lock();
        try {
            if (enrolled.size() > capacity) {
                throw new IllegalStateException("over capacity");
            }
            for (String id : waitlist) {
                if (enrolled.contains(id)) {
                    throw new IllegalStateException("learner both enrolled and waitlisted: " + id);
                }
            }
            // Work-conserving: a free seat never coexists with a waiting learner.
            if (enrolled.size() < capacity && !waitlist.isEmpty()) {
                throw new IllegalStateException("seat open while learners are waiting");
            }
        } finally {
            lock.unlock();
        }
    }

    // ---------------------------------------------------------------- commands

    public Result enroll(String learnerId) {
        if (!isValidId(learnerId)) {
            return Result.of(Outcome.INVALID_REQUEST, null, "invalid learner id: " + quote(learnerId));
        }
        lock.lock();
        try {
            // Duplicate checks first: a repeated request is idempotent regardless of whether
            // the learner's record changed in the meantime.
            if (enrolled.contains(learnerId)) {
                return Result.of(Outcome.ALREADY_ENROLLED, learnerId, "learner is already enrolled");
            }
            if (waitlist.contains(learnerId)) {
                return Result.of(Outcome.ALREADY_WAITLISTED, learnerId,
                        "learner is already waitlisted at position " + waitlistPosition(learnerId));
            }
            Optional<Set<String>> completed = directory.completedCourses(learnerId);
            if (completed.isEmpty()) {
                return Result.of(Outcome.UNKNOWN_LEARNER, learnerId, "learner not found");
            }
            Set<String> missing = new TreeSet<>(prerequisites);
            missing.removeAll(completed.get());
            if (!missing.isEmpty()) {
                return Result.of(Outcome.PREREQUISITE_NOT_MET, learnerId,
                        "missing prerequisites: " + String.join(", ", missing));
            }
            if (enrolled.size() < capacity) {
                // The work-conserving invariant guarantees the waitlist is empty here.
                enrolled.add(learnerId);
                return Result.of(Outcome.ENROLLED, learnerId, "enrolled");
            }
            waitlist.add(learnerId);
            return Result.of(Outcome.WAITLISTED, learnerId,
                    "course full; waitlisted at position " + waitlist.size());
        } finally {
            lock.unlock();
        }
    }

    public Result drop(String learnerId) {
        if (!isValidId(learnerId)) {
            return Result.of(Outcome.INVALID_REQUEST, null, "invalid learner id: " + quote(learnerId));
        }
        lock.lock();
        try {
            if (enrolled.remove(learnerId)) {
                List<String> promoted = new ArrayList<>();
                List<String> removed = new ArrayList<>();
                promoteLocked(promoted, removed);
                return new Result(Outcome.DROPPED, learnerId, "dropped", promoted, removed);
            }
            if (waitlist.remove(learnerId)) {
                return Result.of(Outcome.LEFT_WAITLIST, learnerId, "removed from waitlist");
            }
            return Result.of(Outcome.NOT_REGISTERED, learnerId,
                    "learner is not enrolled or waitlisted; nothing changed");
        } finally {
            lock.unlock();
        }
    }

    // ---------------------------------------------------------------- internals

    /** Fill open seats from the head of the waitlist. Caller must hold the lock. */
    private void promoteLocked(List<String> promoted, List<String> removedIneligible) {
        while (enrolled.size() < capacity && !waitlist.isEmpty()) {
            String candidate = waitlist.removeFirst();
            if (isEligible(candidate)) {
                enrolled.add(candidate);
                promoted.add(candidate);
            } else {
                removedIneligible.add(candidate); // skip-and-remove policy
            }
        }
    }

    private int waitlistPosition(String learnerId) {
        int position = 1;
        for (String id : waitlist) {
            if (id.equals(learnerId)) {
                return position;
            }
            position++;
        }
        throw new IllegalStateException("not waitlisted: " + learnerId);
    }

    private static boolean isValidId(String learnerId) {
        return learnerId != null && !learnerId.isBlank() && learnerId.equals(learnerId.strip());
    }

    private static String quote(String s) {
        return s == null ? "null" : "'" + s + "'";
    }

    public String offeringId() {
        return offeringId;
    }

    public int capacity() {
        return capacity;
    }
}
