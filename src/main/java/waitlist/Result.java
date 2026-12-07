package waitlist;

import java.util.List;

/**
 * Outcome of one enroll/drop request.
 *
 * @param learnerId         the request's learner id, or null if the request was invalid
 * @param promoted          for DROPPED: learners moved from the waitlist into the freed seat(s)
 * @param removedIneligible for DROPPED: learners removed from the waitlist because they were
 *                          no longer eligible when they reached the head
 */
public record Result(
        Outcome outcome,
        String learnerId,
        String message,
        List<String> promoted,
        List<String> removedIneligible) {

    public Result {
        promoted = List.copyOf(promoted);
        removedIneligible = List.copyOf(removedIneligible);
    }

    static Result of(Outcome outcome, String learnerId, String message) {
        return new Result(outcome, learnerId, message, List.of(), List.of());
    }

    public boolean changedState() {
        return outcome.changesState();
    }
}
