package waitlist;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

/**
 * Minimal command-line driver for one in-memory offering.
 *
 * <pre>
 * java -jar target/course-waitlist-1.0.0.jar --capacity 2 --prereq CS101 \
 *     --learner alice:CS101 --learner bob:CS101 --learner carol:CS101 --learner dave
 * </pre>
 * Then type commands on stdin, one per line:
 * {@code enroll <id> | drop <id> | grant <id> <COURSE> | revoke <id> <COURSE> | show | help | quit}
 */
public final class Cli {

    static final String HELP =
            "commands: enroll <id> | drop <id> | grant <id> <COURSE> | revoke <id> <COURSE> | show | help | quit";
    static final String USAGE =
            "usage: --capacity N [--offering ID] [--prereq COURSE]... [--learner id[:COURSE1,COURSE2]]...";

    private final CourseOffering offering;
    private final LearnerDirectory directory;

    Cli(CourseOffering offering, LearnerDirectory directory) {
        this.offering = offering;
        this.directory = directory;
    }

    /** Parses arguments into a CLI bound to a fresh offering. Throws IllegalArgumentException on bad input. */
    static Cli build(String... args) {
        String offeringId = "COURSE-1";
        Integer capacity = null;
        List<String> prereqs = new ArrayList<>();
        LearnerDirectory directory = new LearnerDirectory();
        for (int i = 0; i < args.length; i++) {
            String flag = args[i];
            if (i + 1 >= args.length) {
                throw new IllegalArgumentException("missing value for " + flag);
            }
            String value = args[++i];
            switch (flag) {
                case "--offering" -> offeringId = value;
                case "--capacity" -> {
                    try {
                        capacity = Integer.parseInt(value);
                    } catch (NumberFormatException e) {
                        throw new IllegalArgumentException("capacity must be a positive integer");
                    }
                }
                case "--prereq" -> prereqs.add(value);
                case "--learner" -> {
                    String[] parts = value.split(":", 2);
                    List<String> courses = parts.length > 1 && !parts[1].isEmpty()
                            ? Arrays.asList(parts[1].split(","))
                            : List.of();
                    directory.put(parts[0], courses);
                }
                default -> throw new IllegalArgumentException("unknown option: " + flag);
            }
        }
        if (capacity == null) {
            throw new IllegalArgumentException("--capacity is required");
        }
        return new Cli(new CourseOffering(offeringId, capacity, directory, prereqs), directory);
    }

    /** One parsed input line. Sealed, so the dispatch switch in {@link #run} is exhaustive. */
    sealed interface Command {
        record Help() implements Command {}
        record Show() implements Command {}
        record Quit() implements Command {}
        record Enroll(String learnerId) implements Command {}
        record Drop(String learnerId) implements Command {}
        record Grant(String learnerId, String course) implements Command {}
        record Revoke(String learnerId, String course) implements Command {}
        record Unrecognised(String line) implements Command {}

        /** Parses a non-blank line. Wrong arity or an unknown verb yields {@link Unrecognised}. */
        static Command parse(String line) {
            String[] parts = line.split("\\s+");
            List<String> args = Arrays.asList(parts).subList(1, parts.length);
            return switch (parts[0].toLowerCase()) {
                case "quit", "exit" -> new Quit();
                case "help" -> new Help();
                case "show" -> new Show();
                case "enroll" -> args.size() == 1 ? new Enroll(args.get(0)) : new Unrecognised(line);
                case "drop" -> args.size() == 1 ? new Drop(args.get(0)) : new Unrecognised(line);
                case "grant" -> args.size() == 2 ? new Grant(args.get(0), args.get(1)) : new Unrecognised(line);
                case "revoke" -> args.size() == 2 ? new Revoke(args.get(0), args.get(1)) : new Unrecognised(line);
                default -> new Unrecognised(line);
            };
        }
    }

    void run(BufferedReader in, PrintStream out) throws IOException {
        String raw;
        while ((raw = in.readLine()) != null) {
            String line = raw.strip();
            if (line.isEmpty()) {
                continue;
            }
            switch (Command.parse(line)) {
                case Command.Quit() -> {
                    return;
                }
                case Command.Help() -> out.println(HELP);
                case Command.Show() -> printSnapshot(out, offering.snapshot());
                case Command.Enroll(String id) -> printResult(out, offering.enroll(id));
                case Command.Drop(String id) -> printResult(out, offering.drop(id));
                case Command.Grant(String id, String course) -> updateRecord(out, id, set -> set.add(course));
                case Command.Revoke(String id, String course) -> updateRecord(out, id, set -> set.remove(course));
                case Command.Unrecognised(String text) ->
                        out.println("unrecognised command: '" + text + "'. " + HELP);
            }
        }
    }

    private static void printSnapshot(PrintStream out, Snapshot s) {
        out.println(s.offeringId() + " capacity=" + s.capacity() + " seats_available=" + s.seatsAvailable());
        out.println("  enrolled: " + joinOrDash(s.enrolled()));
        out.println("  waitlist: " + joinOrDash(s.waitlist()));
    }

    private static void printResult(PrintStream out, Result r) {
        out.println(r.outcome().label() + ": " + r.message());
        if (!r.promoted().isEmpty()) {
            out.println("  promoted: " + String.join(", ", r.promoted()));
        }
        if (!r.removedIneligible().isEmpty()) {
            out.println("  removed from waitlist (no longer eligible): "
                    + String.join(", ", r.removedIneligible()));
        }
    }

    private void updateRecord(PrintStream out, String learnerId, Consumer<Set<String>> change) {
        var current = directory.completedCourses(learnerId);
        if (current.isEmpty()) {
            out.println("unknown learner: " + learnerId);
            return;
        }
        Set<String> updated = new HashSet<>(current.get());
        change.accept(updated);
        directory.put(learnerId, updated);
        out.println(learnerId + " completed: " + joinOrDash(new TreeSet<>(updated)));
    }

    private static String joinOrDash(Iterable<String> items) {
        String joined = String.join(", ", items);
        return joined.isEmpty() ? "-" : joined;
    }

    public static void main(String[] args) throws IOException {
        Cli cli;
        try {
            cli = build(args);
        } catch (IllegalArgumentException e) {
            System.err.println("error: " + e.getMessage());
            System.err.println(USAGE);
            System.exit(2);
            return;
        }
        if (System.console() != null) {
            System.out.println(HELP);
        }
        cli.run(new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)), System.out);
    }
}
