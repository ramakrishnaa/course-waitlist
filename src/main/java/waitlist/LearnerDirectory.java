package waitlist;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory stand-in for the learner/transcript system: learner id -> completed course codes.
 *
 * <p>A learner absent from the directory is unknown and cannot register. Records may change at
 * any time (a grade is corrected, a record is removed), which is why {@link CourseOffering}
 * re-checks eligibility at promotion time. Thread-safe.
 */
public final class LearnerDirectory {

    private final Map<String, Set<String>> completed = new ConcurrentHashMap<>();

    public void put(String learnerId, Collection<String> completedCourses) {
        completed.put(learnerId, Set.copyOf(completedCourses));
    }

    public void remove(String learnerId) {
        completed.remove(learnerId);
    }

    /** The learner's completed courses, or empty if the learner is unknown. */
    public Optional<Set<String>> completedCourses(String learnerId) {
        return Optional.ofNullable(completed.get(learnerId));
    }
}
