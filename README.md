# 🐚 Build Your Own Shell — Java

A POSIX-style shell built in Java, implementing every stage of the
[CodeCrafters "Build Your Own Shell"](https://app.codecrafters.io/courses/shell/overview) challenge.

---

## Quick start

**Requires Java 17+ with JDK (`javac` on PATH).**

```bash
# Option A – run script
chmod +x run.sh
./run.sh

# Option B – Maven fat jar
mvn package -q
java -jar target/shell.jar

# Option C – manual
mkdir -p out
javac -d out src/main/java/shell/Main.java
java -cp out shell.Main
```

---

## Features implemented

| Stage group            | Commands / behaviour                                      |
|------------------------|-----------------------------------------------------------|
| **REPL**               | Print `$ ` prompt, read line, loop forever                |
| **Invalid commands**   | `command: command not found` error message                |
| **exit**               | `exit [code]` — terminate with optional exit code         |
| **echo**               | `echo [args…]` — print arguments space-separated          |
| **type**               | `type <name>` — builtin vs PATH lookup                    |
| **pwd**                | Print current working directory                           |
| **cd**                 | Absolute, relative, and `~` (home) paths                  |
| **Run external**       | Locate via `$PATH`, `execve`-equivalent via ProcessBuilder|
| **history**            | `history [n]` — list last n commands                      |
| **Single quotes**      | Everything inside `'…'` is literal                        |
| **Double quotes**      | Backslash escapes `\" \\ \$ \`` inside `"…"`              |
| **Backslash**          | Outside quotes: next char is literal; `\<newline>` = join |
| **Redirect stdout**    | `cmd > file`  — truncate & write                          |
| **Append stdout**      | `cmd >> file` — append                                    |
| **Redirect stderr**    | `cmd 2> file` — truncate & write                          |
| **Append stderr**      | `cmd 2>> file` — append                                   |

---

## Project layout

```
shell/
├── pom.xml                           Maven build (Java 17, JUnit 5, shade plugin)
├── run.sh                            Quick compile-and-run script
└── src/
    ├── main/java/shell/
    │   └── Main.java                 Entire shell (~300 lines)
    └── test/java/shell/
        └── MainTest.java             JUnit 5 tokeniser tests
```

---

## Architecture

### `Main.run()` — REPL loop
Reads one line at a time from stdin, saves it to history, calls `execute()`.

### `execute(line)` — dispatcher
1. Calls `parseRedirection()` to strip `>`, `>>`, `2>`, `2>>` operators and
   open the target files as `PrintStream`s replacing `System.out` / `System.err`.
2. Calls `tokenise()` to split the remaining command into tokens.
3. Checks if the first token is a built-in; if so, calls `runBuiltin()`,
   otherwise calls `runExternal()`.
4. Restores original streams in a `finally` block.

### `tokenise(input)` — quoting-aware lexer
A single-pass state machine:

| State        | Trigger            | Behaviour                                       |
|--------------|--------------------|-------------------------------------------------|
| Normal       | `'`                | Enter single-quote mode                         |
| Normal       | `"`                | Enter double-quote mode                         |
| Normal       | `\`                | Append next char literally (`\<newline>` → join)|
| Normal       | space / tab        | Flush current token                             |
| Single-quote | everything         | Append literally until closing `'`              |
| Double-quote | `\` + special char | Expand `\"`, `\\`, `\$`, `` \` ``, `\<newline>` |
| Double-quote | `\` + other        | Keep backslash                                  |

### `parseRedirection(line)` — operator stripper
Scans the raw line (skipping quoted sections) for `>`, `>>`, `2>`, `2>>`,
records the target file name and append flag, and returns the cleaned
command string.

### `runExternal(cmd, args)` — process spawning
Uses `ProcessBuilder` with `cwd` as the working directory.
When redirection is active, stdout/stderr are piped and re-emitted through
the (potentially redirected) `System.out` / `System.err`.

---

## Running the tests

```bash
mvn test          # requires Maven
# or manually:
javac -d out -cp out:path/to/junit-platform-console.jar \
      src/test/java/shell/MainTest.java
```

---

## Extending further (CodeCrafters advanced stages)

| Feature              | Hint                                                              |
|----------------------|-------------------------------------------------------------------|
| Pipelines `│`        | Split on unquoted `│`, chain `ProcessBuilder` with piped streams |
| Background jobs `&`  | `ProcessBuilder.start()` without `waitFor()`; track in a `Map`   |
| Tab completion       | Switch stdin to raw mode via JNA/JLine; intercept `\t`            |
| History persistence  | Read/write `~/.shell_history` on startup/exit                    |
| Variable expansion   | Store a `Map<String,String>`, expand `$VAR` and `${VAR}` in tokeniser |
| `declare` builtin    | Validate name with regex `[A-Za-z_][A-Za-z0-9_]*`, store in map  |
