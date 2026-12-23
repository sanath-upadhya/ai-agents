package testwriter.run;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads compile errors out of Maven's console output. */
public final class MavenOutput {

    /** {@code [ERROR] /path/to/File.java:[12,5] cannot find symbol} */
    private static final Pattern COMPILE_ERROR =
            Pattern.compile("^\\[ERROR\\] (.+?\\.java):\\[(\\d+)(?:,(\\d+))?\\] (.*)$", Pattern.MULTILINE);

    /** Lines that follow a compile error and add detail, like "  symbol:   method foo()". */
    private static final Pattern DETAIL = Pattern.compile("^\\[ERROR\\]\\s{2,}(symbol|location|required|found|reason)\\b.*$");

    private MavenOutput() {
    }

    /**
     * Each compile error as "src/test/java/.../FooGeneratedTest.java:12: message", with the
     * path made relative to the project and any symbol/location lines joined on.
     */
    public static List<String> compileErrors(String output, Path projectDir) {
        List<String> errors = new ArrayList<>();
        String root = projectDir.toAbsolutePath().normalize().toString().replace('\\', '/');
        String[] lines = output.split("\\R");
        for (int i = 0; i < lines.length; i++) {
            Matcher m = COMPILE_ERROR.matcher(lines[i]);
            if (!m.matches()) {
                continue;
            }
            String file = m.group(1).replace('\\', '/');
            if (file.startsWith(root + "/")) {
                file = file.substring(root.length() + 1);
            }
            StringBuilder error = new StringBuilder(file + ":" + m.group(2) + ": " + m.group(4).strip());
            while (i + 1 < lines.length && DETAIL.matcher(lines[i + 1]).matches()) {
                error.append(" (").append(lines[++i].replaceFirst("^\\[ERROR\\]\\s+", "").replaceAll("\\s+", " ")).append(")");
            }
            if (!errors.contains(error.toString())) {
                errors.add(error.toString());
            }
        }
        return errors;
    }

    /** The last {@code n} lines, minus Maven's generic "re-run with -e" advice. */
    public static String tail(String output, int n) {
        List<String> kept = new ArrayList<>();
        for (String line : output.split("\\R")) {
            if (line.contains("Re-run Maven") || line.contains("[Help 1]") || line.contains("-> [Help")
                    || line.contains("full stack trace") || line.matches("\\[ERROR\\]\\s*")) {
                continue;
            }
            kept.add(line);
        }
        return String.join("\n", kept.subList(Math.max(0, kept.size() - n), kept.size()));
    }
}
