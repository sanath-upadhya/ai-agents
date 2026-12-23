package upgrader.build;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Reads a Maven log and pulls out what the model needs: how far the build got, each
 * compile error with its file and line, each failing test, and the lines of our own
 * code in the stack traces. Maven's boilerplate ("Re-run Maven using the -X switch...")
 * is dropped, and errors Maven prints twice are kept once.
 */
public final class BuildOutputParser {

    private static final Pattern COMPILE_ERROR =
            Pattern.compile("^\\[ERROR] (.+\\.java):\\[(\\d+),(\\d+)] (.*)$");
    /** Surefire's summary lines, e.g. "[ERROR]   OrderBookTest.groupsOrdersByDesk:21 ? NoSuchMethod ...". */
    private static final Pattern TEST_SUMMARY =
            Pattern.compile("^\\[ERROR]\\s{2,}([A-Za-z_$][\\w$]*)\\.([\\w$\\[\\]\\-, ]+?)(?::(\\d+))?\\s+(.*)$");
    /** A stack frame, e.g. "at com.example.orders.Order.<init>(Order.java:20)". */
    private static final Pattern FRAME = Pattern.compile("^\\s*at ([\\w$.]+)\\.([\\w$<>]+)\\(([\\w$]+\\.java):(\\d+)\\)");
    private static final int MAX_EXCERPT_CHARS = 8000;

    private BuildOutputParser() {
    }

    public static BuildResult parse(String output, int exitCode, Path project, Duration took) {
        List<String> lines = output.lines().toList();
        Phase phase = exitCode == 0 ? Phase.PASSED : phaseOf(output);
        Map<String, BuildError> errors = new LinkedHashMap<>();
        Map<String, String> sources = exitCode == 0 ? Map.of() : sourceIndex(project);
        StringBuilder excerpt = new StringBuilder();

        boolean inTestSummary = false;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            Matcher compile = COMPILE_ERROR.matcher(line);
            if (compile.matches()) {
                String file = relative(project, compile.group(1));
                StringBuilder message = new StringBuilder(compile.group(4).strip());
                // The compiler puts details ("symbol: ...", "location: ...") on the lines after.
                int j = i + 1;
                while (j < lines.size() && isDetail(lines.get(j))) {
                    message.append(" | ").append(lines.get(j).replaceFirst("^\\[ERROR]", "").strip());
                    j++;
                }
                BuildError error = new BuildError(file, Integer.parseInt(compile.group(2)), message.toString());
                if (errors.putIfAbsent(error.key(), error) == null) {
                    excerpt.append(line).append('\n');
                    for (int k = i + 1; k < j; k++) {
                        excerpt.append(lines.get(k)).append('\n');
                    }
                }
                i = j - 1;
                continue;
            }
            if (line.matches("^\\[ERROR] (Failures|Errors):\\s*$")) {
                inTestSummary = true;
                excerpt.append(line).append('\n');
                continue;
            }
            if (inTestSummary) {
                Matcher test = TEST_SUMMARY.matcher(line);
                if (test.matches()) {
                    String file = sources.get(test.group(1));
                    int lineNo = test.group(3) == null ? 0 : Integer.parseInt(test.group(3));
                    BuildError error = new BuildError(file, lineNo,
                            "test " + test.group(1) + "." + test.group(2).strip() + " failed: " + test.group(4).strip());
                    errors.putIfAbsent(error.key(), error);
                    excerpt.append(line).append('\n');
                    continue;
                }
                inTestSummary = false;
            }
            if (line.contains("<<< FAILURE!") || line.contains("<<< ERROR!")) {
                excerpt.append(line).append('\n');
                // The exception message, then only the frames from this project's own code.
                int j = i + 1;
                if (j < lines.size()) {
                    excerpt.append(lines.get(j)).append('\n');
                    j++;
                }
                while (j < lines.size() && !lines.get(j).isBlank() && !lines.get(j).startsWith("[")) {
                    Matcher frame = FRAME.matcher(lines.get(j));
                    if (frame.find() && sources.containsKey(simpleName(frame.group(1)))) {
                        excerpt.append(lines.get(j)).append("   <- ")
                                .append(sources.get(simpleName(frame.group(1)))).append('\n');
                    }
                    j++;
                }
                i = j - 1;
                continue;
            }
            if (isUsefulError(line)) {
                excerpt.append(line).append('\n');
            }
        }

        if (phase != Phase.PASSED && errors.isEmpty()) {
            // Nothing we could pin to a file: keep the error lines themselves as errors.
            for (String line : lines) {
                if (isUsefulError(line)) {
                    String text = line.replaceFirst("^\\[ERROR]\\s*", "");
                    BuildError e = new BuildError(null, 0, text);
                    errors.putIfAbsent(e.key(), e);
                    if (errors.size() >= 20) {
                        break;
                    }
                }
            }
            if (excerpt.isEmpty()) {
                excerpt.append(tail(output, 60));
            }
        }
        String text = shortenPaths(excerpt.toString(), project);
        if (text.length() > MAX_EXCERPT_CHARS) {
            text = text.substring(0, MAX_EXCERPT_CHARS) + "\n... (log cut short)\n";
        }
        return new BuildResult(phase, List.copyOf(errors.values()), text, took, false);
    }

    static Phase phaseOf(String output) {
        if (output.contains("Could not resolve dependencies") || output.contains("Could not find artifact")
                || output.contains("Could not transfer artifact")) {
            return Phase.RESOLVE;
        }
        if (output.contains("(default-testCompile)")) {
            return Phase.TEST_COMPILE;
        }
        if (output.contains("(default-compile)")) {
            return Phase.COMPILE;
        }
        if (output.contains("maven-surefire-plugin") || output.contains("There are test failures")
                || output.matches("(?s).*Tests run: \\d+, Failures: \\d+, Errors: \\d+.*")) {
            return Phase.TESTS;
        }
        return Phase.OTHER;
    }

    /**
     * Maps a class's simple name to its file, e.g. "Order" to
     * "src/main/java/com/example/orders/Order.java", so test failures and stack frames
     * can point at real files. If two classes share a name, the first one found wins.
     */
    static Map<String, String> sourceIndex(Path project) {
        Map<String, String> index = new HashMap<>();
        if (project == null || !Files.isDirectory(project)) {
            return index;
        }
        try (Stream<Path> files = Files.walk(project)) {
            files.filter(p -> p.toString().endsWith(".java"))
                    .map(p -> project.relativize(p).toString().replace('\\', '/'))
                    .filter(p -> !p.matches("(^|.*/)(target|\\.git)/.*"))
                    .sorted()
                    .forEach(p -> index.putIfAbsent(p.substring(p.lastIndexOf('/') + 1, p.length() - 5), p));
        } catch (IOException ignored) {
            // no index: errors just won't have a file
        }
        return index;
    }

    private static boolean isDetail(String line) {
        if (line.startsWith("[INFO]") || line.startsWith("[WARNING]") || line.isBlank()) {
            return false;
        }
        if (!line.startsWith("[")) {
            return true; // "  symbol:   method firstNonNull(...)"
        }
        // "[ERROR]   symbol: ..." in Maven's second copy of the error
        return line.matches("^\\[ERROR]\\s{2,}(symbol|location|required|found|reason|where).*");
    }

    private static boolean isUsefulError(String line) {
        if (!line.startsWith("[ERROR]")) {
            return false;
        }
        String rest = line.substring(7).strip();
        return !rest.isEmpty()
                && !rest.startsWith("->")
                && !rest.startsWith("To see the full stack trace")
                && !rest.startsWith("Re-run Maven")
                && !rest.startsWith("For more information")
                && !rest.startsWith("[Help")
                && !rest.startsWith("See dump files")
                && !rest.startsWith("COMPILATION ERROR")
                && !rest.startsWith("After correcting the problems")
                && !rest.startsWith("mvn <args>")
                && !COMPILE_ERROR.matcher(line).matches()
                && !rest.matches("(symbol|location|required|found|reason|where):.*");
    }

    private static String relative(Path project, String file) {
        if (project == null) {
            return file;
        }
        try {
            Path p = Path.of(file);
            Path base = project.toAbsolutePath().normalize();
            Path real = p.toAbsolutePath().normalize();
            if (real.startsWith(base)) {
                return base.relativize(real).toString().replace('\\', '/');
            }
            // macOS reports /private/var/... for /var/...; compare real paths too.
            Path realBase = base.toRealPath();
            Path realFile = Files.exists(real) ? real.toRealPath() : real;
            if (realFile.startsWith(realBase)) {
                return realBase.relativize(realFile).toString().replace('\\', '/');
            }
        } catch (Exception ignored) {
            // keep it as Maven wrote it
        }
        return file;
    }

    /** Writes paths relative to the project, as the file headers in the prompt are. */
    static String shortenPaths(String text, Path project) {
        if (project == null) {
            return text;
        }
        String out = text.replace(project.toAbsolutePath().normalize() + "/", "");
        try {
            out = out.replace(project.toRealPath() + "/", "");
        } catch (IOException ignored) {
            // the folder is gone; keep what we have
        }
        return out;
    }

    private static String simpleName(String className) {
        String name = className.substring(className.lastIndexOf('.') + 1);
        int inner = name.indexOf('$');
        return inner >= 0 ? name.substring(0, inner) : name;
    }

    private static String tail(String output, int lines) {
        List<String> all = output.lines().toList();
        List<String> last = new ArrayList<>(all.subList(Math.max(0, all.size() - lines), all.size()));
        return String.join("\n", last) + "\n";
    }
}
