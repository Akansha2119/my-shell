package shell;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class MainTest {

    // ── Tokeniser tests ──────────────────────────────────────────────────────

    @Test
    void simpleCommand() {
        assertEquals(List.of("echo", "hello", "world"), Main.tokenise("echo hello world"));
    }

    @Test
    void singleQuotes_preserveSpaces() {
        assertEquals(List.of("echo", "hello world"), Main.tokenise("echo 'hello world'"));
    }

    @Test
    void singleQuotes_noEscaping() {
        // backslash inside single quotes is literal
        assertEquals(List.of("echo", "it's"), Main.tokenise("echo 'it'\\''s'"));
    }

    @Test
    void doubleQuotes_preserveSpaces() {
        assertEquals(List.of("echo", "hello world"), Main.tokenise("echo \"hello world\""));
    }

    @Test
    void doubleQuotes_backslashBeforeQuote() {
        assertEquals(List.of("echo", "say \"hi\""), Main.tokenise("echo \"say \\\"hi\\\"\""));
    }

    @Test
    void backslashOutsideQuotes() {
        assertEquals(List.of("echo", "hello world"), Main.tokenise("echo hello\\ world"));
    }

    @Test
    void mixedQuoting() {
        // echo 'foo'"bar" -> foobar as one token
        assertEquals(List.of("echo", "foobar"), Main.tokenise("echo 'foo'\"bar\""));
    }

    @Test
    void emptyInput() {
        assertEquals(List.of(), Main.tokenise(""));
    }

    @Test
    void blankInput() {
        assertEquals(List.of(), Main.tokenise("   "));
    }

    @Test
    void multipleSpacesBetweenArgs() {
        assertEquals(List.of("ls", "-la", "/tmp"), Main.tokenise("ls   -la   /tmp"));
    }

    @Test
    void singleQuotedEmptyString() {
        assertEquals(List.of("echo", ""), Main.tokenise("echo ''"));
    }

    @Test
    void doubleQuotedEmptyString() {
        assertEquals(List.of("echo", ""), Main.tokenise("echo \"\""));
    }

    @Test
    void backslashNewlineContinuation() {
        // backslash + newline should produce no character (line continuation)
        List<String> tokens = Main.tokenise("echo foo\\\nbar");
        assertEquals(List.of("echo", "foobar"), tokens);
    }
}
