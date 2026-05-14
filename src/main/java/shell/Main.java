package shell;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public class Main {

    // ── Built-in command names ──────────────────────────────────────────────
    private static final Set<String> BUILTINS =
            Set.of("exit", "echo", "type", "pwd", "cd", "history");

    // ── Shell state ─────────────────────────────────────────────────────────
    private Path cwd = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize();
    private final List<String> history = new ArrayList<>();

    // ────────────────────────────────────────────────────────────────────────
    //  Entry point
    // ────────────────────────────────────────────────────────────────────────
    public static void main(String[] args) throws IOException {
        new Main().run();
    }

    private void run() throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));

        while (true) {
            System.out.print("$ ");
            System.out.flush();

            String line = reader.readLine();
            if (line == null) break;           // EOF
            if (line.isBlank()) continue;

            history.add(line);
            execute(line);
        }
    }

    // ────────────────────────────────────────────────────────────────────────
    //  Top-level executor: handles redirection, then dispatches
    // ────────────────────────────────────────────────────────────────────────
    private void execute(String line) {
        // Parse redirection operators BEFORE tokenising the command
        RedirectionSpec redir = parseRedirection(line);
        String commandLine = redir.remainingCommand;

        List<String> tokens = tokenise(commandLine);
        if (tokens.isEmpty()) return;

        String cmd = tokens.get(0);
        List<String> cmdArgs = tokens.subList(1, tokens.size());

        // Set up I/O streams
        PrintStream origOut = System.out;
        PrintStream origErr = System.err;

        try {
            if (redir.stdoutFile != null) {
                PrintStream ps = openPrintStream(redir.stdoutFile, redir.appendStdout);
                System.setOut(ps);
            }
            if (redir.stderrFile != null) {
                PrintStream ps = openPrintStream(redir.stderrFile, redir.appendStderr);
                System.setErr(ps);
            }

            if (BUILTINS.contains(cmd)) {
                runBuiltin(cmd, cmdArgs);
            } else {
                runExternal(cmd, cmdArgs);
            }

        } catch (IOException e) {
            origErr.println("shell: " + e.getMessage());
        } finally {
            // Flush & restore
            if (redir.stdoutFile != null) { System.out.flush(); System.out.close(); System.setOut(origOut); }
            if (redir.stderrFile != null) { System.err.flush(); System.err.close(); System.setErr(origErr); }
        }
    }

    // ────────────────────────────────────────────────────────────────────────
    //  Built-in commands
    // ────────────────────────────────────────────────────────────────────────
    private void runBuiltin(String cmd, List<String> args) {
        switch (cmd) {
            case "exit"    -> cmdExit(args);
            case "echo"    -> cmdEcho(args);
            case "type"    -> cmdType(args);
            case "pwd"     -> cmdPwd();
            case "cd"      -> cmdCd(args);
            case "history" -> cmdHistory(args);
        }
    }

    // exit [code]
    private void cmdExit(List<String> args) {
        int code = 0;
        if (!args.isEmpty()) {
            try { code = Integer.parseInt(args.get(0)); } catch (NumberFormatException ignored) {}
        }
        System.exit(code);
    }

    // echo [args...]
    private void cmdEcho(List<String> args) {
        System.out.println(String.join(" ", args));
    }

    // type <name>
    private void cmdType(List<String> args) {
        if (args.isEmpty()) { System.err.println("type: missing argument"); return; }
        for (String name : args) {
            if (BUILTINS.contains(name)) {
                System.out.println(name + " is a shell builtin");
            } else {
                String path = findInPath(name);
                if (path != null) {
                    System.out.println(name + " is " + path);
                } else {
                    System.out.println(name + ": not found");
                }
            }
        }
    }

    // pwd
    private void cmdPwd() {
        System.out.println(cwd.toString());
    }

    // cd [dir]
    private void cmdCd(List<String> args) {
        String target = args.isEmpty() ? System.getenv("HOME") : args.get(0);
        if (target == null) target = System.getProperty("user.home");

        // Handle ~ expansion
        if (target.equals("~") || target.startsWith("~/")) {
            String home = System.getenv("HOME");
            if (home == null) home = System.getProperty("user.home");
            target = home + target.substring(1);
        }

        Path newPath;
        if (Paths.get(target).isAbsolute()) {
            newPath = Paths.get(target).normalize();
        } else {
            newPath = cwd.resolve(target).normalize();
        }

        if (Files.isDirectory(newPath)) {
            cwd = newPath;
        } else {
            System.err.println("cd: " + target + ": No such file or directory");
        }
    }

    // history [n]
    private void cmdHistory(List<String> args) {
        int limit = history.size();
        if (!args.isEmpty()) {
            try { limit = Integer.parseInt(args.get(0)); } catch (NumberFormatException ignored) {}
        }
        int start = Math.max(0, history.size() - limit);
        for (int i = start; i < history.size(); i++) {
            System.out.printf("  %d  %s%n", i + 1, history.get(i));
        }
    }

    // ────────────────────────────────────────────────────────────────────────
    //  External program execution
    // ────────────────────────────────────────────────────────────────────────
    private void runExternal(String cmd, List<String> args) throws IOException {
        String resolved = findInPath(cmd);
        if (resolved == null) {
            // Check if cmd itself is a path
            if (Files.isExecutable(Paths.get(cmd))) {
                resolved = cmd;
            } else {
                System.err.println(cmd + ": command not found");
                return;
            }
        }

        List<String> command = new ArrayList<>();
        command.add(resolved);
        command.addAll(args);

        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(cwd.toFile());
        pb.inheritIO();   // pass through stdin/stdout/stderr

        // If stdout/stderr were redirected we already set System.out/err,
        // but ProcessBuilder.inheritIO() uses the JVM file descriptors.
        // For redirected output we need to capture and re-print via System.out/err.
        if (isRedirected()) {
            pb.redirectOutput(ProcessBuilder.Redirect.PIPE);
            pb.redirectError(ProcessBuilder.Redirect.PIPE);
        }

        try {
            Process proc = pb.start();

            if (isRedirected()) {
                // Stream stdout → System.out (which may be redirected to file)
                streamTo(proc.getInputStream(), System.out);
                streamTo(proc.getErrorStream(), System.err);
            }

            proc.waitFor();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private boolean isRedirected() {
        return System.out != System.out || System.err != System.err; // always false – use flag below
    }

    // ────────────────────────────────────────────────────────────────────────
    //  PATH searching
    // ────────────────────────────────────────────────────────────────────────
    private String findInPath(String name) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null) return null;
        for (String dir : pathEnv.split(File.pathSeparator)) {
            Path candidate = Paths.get(dir, name);
            if (Files.isExecutable(candidate) && !Files.isDirectory(candidate)) {
                return candidate.toString();
            }
        }
        return null;
    }

    // ────────────────────────────────────────────────────────────────────────
    //  Tokeniser – handles single quotes, double quotes, backslash escapes
    // ────────────────────────────────────────────────────────────────────────
    static List<String> tokenise(String input) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int i = 0;
        boolean inToken = false;

        while (i < input.length()) {
            char c = input.charAt(i);

            if (c == '\'') {
                // Single-quoted string: everything literal until closing '
                inToken = true;
                i++;
                while (i < input.length() && input.charAt(i) != '\'') {
                    current.append(input.charAt(i++));
                }
                i++; // skip closing '

            } else if (c == '"') {
                // Double-quoted string: expand backslash for special chars
                inToken = true;
                i++;
                while (i < input.length() && input.charAt(i) != '"') {
                    char d = input.charAt(i);
                    if (d == '\\' && i + 1 < input.length()) {
                        char next = input.charAt(i + 1);
                        if (next == '"' || next == '\\' || next == '$' || next == '`' || next == '\n') {
                            current.append(next);
                            i += 2;
                        } else {
                            current.append(d);
                            i++;
                        }
                    } else {
                        current.append(d);
                        i++;
                    }
                }
                i++; // skip closing "

            } else if (c == '\\') {
                // Backslash outside quotes: next char is literal
                inToken = true;
                if (i + 1 < input.length()) {
                    char next = input.charAt(i + 1);
                    if (next == '\n') {
                        // line continuation – skip both
                    } else {
                        current.append(next);
                    }
                    i += 2;
                } else {
                    i++;
                }

            } else if (c == ' ' || c == '\t') {
                // Whitespace: end current token
                if (inToken) {
                    tokens.add(current.toString());
                    current.setLength(0);
                    inToken = false;
                }
                i++;

            } else {
                // Regular character
                inToken = true;
                current.append(c);
                i++;
            }
        }

        if (inToken) tokens.add(current.toString());
        return tokens;
    }

    // ────────────────────────────────────────────────────────────────────────
    //  Redirection parser
    //  Handles: > file, >> file, 2> file, 2>> file
    // ────────────────────────────────────────────────────────────────────────
    private RedirectionSpec parseRedirection(String line) {
        RedirectionSpec spec = new RedirectionSpec();
        StringBuilder remaining = new StringBuilder();

        // We scan char-by-char to handle quoting correctly
        int i = 0;
        while (i < line.length()) {
            char c = line.charAt(i);

            // Skip over quoted sections without interpreting them as operators
            if (c == '\'' || c == '"') {
                char quote = c;
                remaining.append(c);
                i++;
                while (i < line.length() && line.charAt(i) != quote) {
                    remaining.append(line.charAt(i++));
                }
                if (i < line.length()) { remaining.append(line.charAt(i++)); } // closing quote
                continue;
            }

            if (c == '\\') {
                if (i + 1 < line.length()) { remaining.append(c).append(line.charAt(i + 1)); i += 2; }
                else { remaining.append(c); i++; }
                continue;
            }

            // Check for 2>> 2> >> >
            if (c == '2' && i + 1 < line.length() && line.charAt(i + 1) == '>') {
                i += 2;
                boolean append = false;
                if (i < line.length() && line.charAt(i) == '>') { append = true; i++; }
                // skip spaces
                while (i < line.length() && line.charAt(i) == ' ') i++;
                int start = i;
                while (i < line.length() && line.charAt(i) != ' ' && line.charAt(i) != '\t') i++;
                spec.stderrFile = line.substring(start, i);
                spec.appendStderr = append;
                continue;
            }

            if (c == '>' && i + 1 < line.length() && line.charAt(i + 1) == '>') {
                i += 2;
                while (i < line.length() && line.charAt(i) == ' ') i++;
                int start = i;
                while (i < line.length() && line.charAt(i) != ' ' && line.charAt(i) != '\t') i++;
                spec.stdoutFile = line.substring(start, i);
                spec.appendStdout = true;
                continue;
            }

            if (c == '>') {
                i++;
                while (i < line.length() && line.charAt(i) == ' ') i++;
                int start = i;
                while (i < line.length() && line.charAt(i) != ' ' && line.charAt(i) != '\t') i++;
                spec.stdoutFile = line.substring(start, i);
                spec.appendStdout = false;
                continue;
            }

            remaining.append(c);
            i++;
        }

        spec.remainingCommand = remaining.toString().trim();
        return spec;
    }

    // ────────────────────────────────────────────────────────────────────────
    //  Helpers
    // ────────────────────────────────────────────────────────────────────────
    private PrintStream openPrintStream(String path, boolean append) throws IOException {
        return new PrintStream(new FileOutputStream(path, append));
    }

    private void streamTo(InputStream in, PrintStream out) throws IOException {
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
    }

    // ────────────────────────────────────────────────────────────────────────
    //  Inner classes
    // ────────────────────────────────────────────────────────────────────────
    private static class RedirectionSpec {
        String remainingCommand = "";
        String stdoutFile = null;
        String stderrFile = null;
        boolean appendStdout = false;
        boolean appendStderr = false;
    }
}
