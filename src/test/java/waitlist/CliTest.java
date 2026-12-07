package waitlist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class CliTest {

    @Test
    void scriptedSession() throws Exception {
        Cli cli = Cli.build("--capacity", "1", "--prereq", "CS101",
                "--learner", "a:CS101", "--learner", "b:CS101", "--learner", "x");
        String script = "enroll a\nenroll b\nenroll x\nenroll a\ndrop a\ndrop a\nshow\nbogus\nquit\nenroll x\n";
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        cli.run(new BufferedReader(new StringReader(script)), new PrintStream(buf, true, StandardCharsets.UTF_8));

        String output = buf.toString(StandardCharsets.UTF_8);
        List<String> lines = output.lines().toList();
        assertEquals("enrolled: enrolled", lines.get(0));
        assertTrue(lines.get(1).startsWith("waitlisted:"));
        assertTrue(lines.get(2).startsWith("prerequisite_not_met:"));
        assertTrue(lines.get(3).startsWith("already_enrolled:"));
        assertEquals(List.of("dropped: dropped", "  promoted: b"), lines.subList(4, 6));
        assertTrue(lines.get(6).startsWith("not_registered:"));
        assertTrue(output.contains("enrolled: b"));
        assertTrue(lines.get(lines.size() - 1).contains("unrecognised command")); // nothing after quit ran
    }

    @Test
    void badArgumentsRejected() {
        assertThrows(IllegalArgumentException.class, () -> Cli.build());
        assertThrows(IllegalArgumentException.class, () -> Cli.build("--capacity", "0"));
        assertThrows(IllegalArgumentException.class, () -> Cli.build("--capacity", "two"));
        assertThrows(IllegalArgumentException.class, () -> Cli.build("--capacity"));
        assertThrows(IllegalArgumentException.class, () -> Cli.build("--capacity", "1", "--bogus", "x"));
    }
}
