package waitlist;

/** Every result the service can return. Callers branch on this, never on message text. */
public enum Outcome {
    // enroll()
    ENROLLED(true),
    WAITLISTED(true),
    ALREADY_ENROLLED(false),
    ALREADY_WAITLISTED(false),
    PREREQUISITE_NOT_MET(false),
    UNKNOWN_LEARNER(false),
    // drop()
    DROPPED(true),
    LEFT_WAITLIST(true),
    NOT_REGISTERED(false),
    // both
    INVALID_REQUEST(false);

    private final boolean changesState;

    Outcome(boolean changesState) {
        this.changesState = changesState;
    }

    /** True if an operation with this outcome modified the offering's state. */
    public boolean changesState() {
        return changesState;
    }

    /** Lower-case name used in CLI output, e.g. {@code prerequisite_not_met}. */
    public String label() {
        return name().toLowerCase();
    }
}
