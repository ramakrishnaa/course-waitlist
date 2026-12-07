package waitlist;

import java.util.List;

/** Immutable, consistent view of one offering. {@code waitlist} is in FIFO order, head first. */
public record Snapshot(String offeringId, int capacity, List<String> enrolled, List<String> waitlist) {

    public Snapshot {
        enrolled = List.copyOf(enrolled);
        waitlist = List.copyOf(waitlist);
    }

    public int seatsAvailable() {
        return capacity - enrolled.size();
    }
}
