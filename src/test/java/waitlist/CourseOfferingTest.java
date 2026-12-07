package waitlist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class CourseOfferingTest {

    static final String PREREQ = "CS101";

    LearnerDirectory directory;
    CourseOffering offering;

    @BeforeEach
    void setUp() {
        directory = new LearnerDirectory();
        for (String id : List.of("a", "b", "c", "d", "e")) {
            directory.put(id, Set.of(PREREQ));
        }
        directory.put("x", Set.of()); // known but missing the prerequisite
        offering = new CourseOffering("CS201-F26", 2, directory, Set.of(PREREQ));
    }

    @AfterEach
    void invariantsHold() {
        // Every test must leave the offering in a consistent state.
        offering.checkInvariants();
    }

    void enrollAll(String... ids) {
        for (String id : ids) {
            offering.enroll(id);
        }
    }

    void assertState(List<String> enrolled, List<String> waitlist) {
        Snapshot s = offering.snapshot();
        assertEquals(enrolled, s.enrolled(), "enrolled");
        assertEquals(waitlist, s.waitlist(), "waitlist");
    }

    @Nested
    @DisplayName("available capacity")
    class AvailableCapacity {
        @Test
        void eligibleLearnerEnrollsWhenSeatFree() {
            Result r = offering.enroll("a");
            assertEquals(Outcome.ENROLLED, r.outcome());
            assertState(List.of("a"), List.of());
            assertEquals(1, offering.snapshot().seatsAvailable());
        }

        @Test
        void noPrerequisitesMeansAnyKnownLearnerIsEligible() {
            LearnerDirectory d = new LearnerDirectory();
            d.put("z", List.of());
            assertEquals(Outcome.ENROLLED, new CourseOffering("OPEN-1", 1, d).enroll("z").outcome());
        }
    }

    @Nested
    @DisplayName("full capacity")
    class FullCapacity {
        @Test
        void eligibleLearnerWaitlistedWhenFull() {
            enrollAll("a", "b");
            Result r = offering.enroll("c");
            assertEquals(Outcome.WAITLISTED, r.outcome());
            assertTrue(r.message().contains("position 1"));
            assertState(List.of("a", "b"), List.of("c"));
        }

        @Test
        void neverExceedsCapacity() {
            enrollAll("a", "b", "c", "d", "e");
            assertState(List.of("a", "b"), List.of("c", "d", "e"));
        }
    }

    @Nested
    @DisplayName("duplicate requests")
    class DuplicateRequests {
        @Test
        void duplicateEnrollWhileEnrolled() {
            offering.enroll("a");
            Result r = offering.enroll("a");
            assertEquals(Outcome.ALREADY_ENROLLED, r.outcome());
            assertFalse(r.changedState());
            assertState(List.of("a"), List.of());
        }

        @Test
        void duplicateEnrollWhileWaitlisted() {
            enrollAll("a", "b", "c");
            Result r = offering.enroll("c");
            assertEquals(Outcome.ALREADY_WAITLISTED, r.outcome());
            assertTrue(r.message().contains("position 1"));
            assertState(List.of("a", "b"), List.of("c"));
        }

        @Test
        void duplicateWaitlistRequestKeepsOriginalPosition() {
            enrollAll("a", "b", "c", "d");
            offering.enroll("c"); // must not move c behind d
            assertState(List.of("a", "b"), List.of("c", "d"));
        }

        @Test
        void duplicateIsIdempotentEvenIfPrereqLaterRevoked() {
            offering.enroll("a");
            directory.put("a", Set.of());
            assertEquals(Outcome.ALREADY_ENROLLED, offering.enroll("a").outcome());
            assertState(List.of("a"), List.of());
        }
    }

    @Nested
    @DisplayName("FIFO promotion")
    class FifoPromotion {
        @Test
        void dropPromotesHeadOfWaitlist() {
            enrollAll("a", "b", "c", "d", "e");
            Result r = offering.drop("a");
            assertEquals(Outcome.DROPPED, r.outcome());
            assertEquals(List.of("c"), r.promoted());
            assertState(List.of("b", "c"), List.of("d", "e"));
        }

        @Test
        void successiveDropsPromoteInArrivalOrder() {
            enrollAll("a", "b", "c", "d", "e");
            List<String> promoted = new ArrayList<>();
            for (String id : List.of("a", "b", "c")) {
                promoted.addAll(offering.drop(id).promoted());
            }
            assertEquals(List.of("c", "d", "e"), promoted);
            assertState(List.of("d", "e"), List.of());
        }

        @Test
        void waitlistedLearnerLeavingDoesNotPromoteOrReorder() {
            enrollAll("a", "b", "c", "d", "e");
            Result r = offering.drop("d");
            assertEquals(Outcome.LEFT_WAITLIST, r.outcome());
            assertEquals(List.of(), r.promoted());
            assertState(List.of("a", "b"), List.of("c", "e"));
        }

        @Test
        void dropWithEmptyWaitlistJustFreesSeat() {
            offering.enroll("a");
            Result r = offering.drop("a");
            assertEquals(Outcome.DROPPED, r.outcome());
            assertEquals(List.of(), r.promoted());
            assertEquals(2, offering.snapshot().seatsAvailable());
        }

        @Test
        void newRequestAfterPromotionGoesToBack() {
            enrollAll("a", "b", "c", "d");
            offering.drop("a"); // c promoted, d still waiting
            assertEquals(Outcome.WAITLISTED, offering.enroll("e").outcome());
            assertState(List.of("b", "c"), List.of("d", "e"));
        }
    }

    @Nested
    @DisplayName("prerequisite failure")
    class PrerequisiteFailure {
        @Test
        void ineligibleLearnerRejectedWithFreeSeat() {
            Result r = offering.enroll("x");
            assertEquals(Outcome.PREREQUISITE_NOT_MET, r.outcome());
            assertTrue(r.message().contains(PREREQ));
            assertState(List.of(), List.of());
        }

        @Test
        void ineligibleLearnerNotWaitlistedWhenFull() {
            enrollAll("a", "b");
            assertEquals(Outcome.PREREQUISITE_NOT_MET, offering.enroll("x").outcome());
            assertState(List.of("a", "b"), List.of());
        }

        @Test
        void unknownLearnerRejected() {
            assertEquals(Outcome.UNKNOWN_LEARNER, offering.enroll("ghost").outcome());
            assertState(List.of(), List.of());
        }

        @Test
        void learnerIneligibleAtPromotionIsSkippedAndRemoved() {
            enrollAll("a", "b", "c", "d", "e");
            directory.put("c", Set.of()); // c's prerequisite revoked while waiting
            Result r = offering.drop("a");
            assertEquals(List.of("d"), r.promoted());
            assertEquals(List.of("c"), r.removedIneligible());
            assertState(List.of("b", "d"), List.of("e"));
            // Removal is final: c does not reappear on a later promotion.
            offering.drop("b");
            assertState(List.of("d", "e"), List.of());
        }

        @Test
        void learnerDeletedFromDirectoryWhileWaitingIsSkipped() {
            enrollAll("a", "b", "c");
            directory.remove("c");
            Result r = offering.drop("a");
            assertEquals(List.of(), r.promoted());
            assertEquals(List.of("c"), r.removedIneligible());
            assertState(List.of("b"), List.of());
        }

        @Test
        void allWaitingIneligibleLeavesSeatOpenAndQueueEmpty() {
            enrollAll("a", "b", "c", "d");
            directory.put("c", Set.of());
            directory.put("d", Set.of());
            Result r = offering.drop("a");
            assertEquals(List.of(), r.promoted());
            assertEquals(List.of("c", "d"), r.removedIneligible());
            assertState(List.of("b"), List.of());
            // Next eligible request takes the open seat directly.
            assertEquals(Outcome.ENROLLED, offering.enroll("e").outcome());
        }

        @Test
        void skippedLearnerMayReapplyAfterRegainingEligibility() {
            enrollAll("a", "b", "c", "d");
            directory.put("c", Set.of());
            offering.drop("a"); // c removed, d promoted
            directory.put("c", Set.of(PREREQ));
            assertEquals(Outcome.WAITLISTED, offering.enroll("c").outcome());
            assertState(List.of("b", "d"), List.of("c"));
        }

        @Test
        void regainedEligibilityBeforePromotionIsHonoured() {
            enrollAll("a", "b", "c");
            directory.put("c", Set.of());
            directory.put("c", Set.of(PREREQ)); // fixed before any seat opened
            assertEquals(List.of("c"), offering.drop("a").promoted());
        }
    }

    @Nested
    @DisplayName("invalid and repeated drops")
    class InvalidAndRepeatedDrops {
        @Test
        void repeatedDropIsAClearNoop() {
            enrollAll("a", "b", "c");
            offering.drop("a");
            Snapshot before = offering.snapshot();
            Result r = offering.drop("a");
            assertEquals(Outcome.NOT_REGISTERED, r.outcome());
            assertFalse(r.changedState());
            assertEquals(List.of(), r.promoted());
            assertEquals(before, offering.snapshot());
        }

        @Test
        void dropOfNeverRegisteredOrUnknownLearner() {
            offering.enroll("a");
            assertEquals(Outcome.NOT_REGISTERED, offering.drop("b").outcome());
            assertEquals(Outcome.NOT_REGISTERED, offering.drop("ghost").outcome());
            assertState(List.of("a"), List.of());
        }

        @ParameterizedTest
        @NullSource
        @ValueSource(strings = {"", "   ", " a", "a ", "\t"})
        void invalidIdsRejectedWithoutStateChange(String bad) {
            offering.enroll("a");
            Result e = offering.enroll(bad);
            Result d = offering.drop(bad);
            assertEquals(Outcome.INVALID_REQUEST, e.outcome());
            assertEquals(Outcome.INVALID_REQUEST, d.outcome());
            assertFalse(e.changedState() || d.changedState());
            assertState(List.of("a"), List.of());
        }

        @ParameterizedTest
        @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
        void invalidCapacityRejected(int capacity) {
            assertThrows(IllegalArgumentException.class,
                    () -> new CourseOffering("X", capacity, new LearnerDirectory()));
        }

        @Test
        void invalidOfferingIdOrDirectoryRejected() {
            LearnerDirectory d = new LearnerDirectory();
            assertThrows(IllegalArgumentException.class, () -> new CourseOffering("", 1, d));
            assertThrows(IllegalArgumentException.class, () -> new CourseOffering(null, 1, d));
            assertThrows(IllegalArgumentException.class, () -> new CourseOffering("X", 1, null));
        }
    }

    @Test
    void resultListsAreImmutable() {
        enrollAll("a", "b", "c");
        Result r = offering.drop("a");
        assertThrows(UnsupportedOperationException.class, () -> r.promoted().add("zz"));
        assertThrows(UnsupportedOperationException.class,
                () -> offering.snapshot().waitlist().add("zz"));
        assertEquals(Arrays.asList("b", "c"), offering.snapshot().enrolled());
    }
}
