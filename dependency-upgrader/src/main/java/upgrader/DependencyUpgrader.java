package upgrader;

import upgrader.build.CommandBuildRunner;
import upgrader.llm.OllamaClient;
import upgrader.notes.ReleaseNotesFetcher;
import upgrader.pom.Coordinates;
import upgrader.report.UpgradeOutcome;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * The command line.
 *
 * <pre>
 *   mvn -q compile exec:java -Dexec.args="--project ../sample-project --library com.google.guava:guava --to 33.8.0-jre"
 * </pre>
 */
public final class DependencyUpgrader {

    private static final String USAGE = """
            Usage: --project DIR --library groupId:artifactId [--to VERSION] [options]

              --project DIR        your Maven project (it is copied; your folder is never changed)
              --library G:A        the library to upgrade, e.g. com.google.guava:guava
              --to VERSION         the version to move to (default: the newest release on Maven Central)

            Options:
              --max-rounds N       most fix rounds before stopping (default 5)
              --model NAME         Ollama model for this run (default qwen3.8:27b, or UPGRADE_MODEL)
              --build "COMMAND"    how to build and test (default: mvn -B -q clean test)
              --notes FILE|URL     release notes to use instead of looking for them
              --no-notes           don't use release notes
              --out DIR            where the run's folder goes (default: upgrades/)
              --show-thinking      print the model's thinking live (it's always saved to thinking.md)
              --open-pr            when the build passes, push a branch and open a draft PR on GitHub
              --pr-repo OWNER/NAME the repo for --open-pr, if origin isn't a github.com address
            """;

    public static void main(String[] args) throws Exception {
        Settings settings = Settings.fromEnv();
        Path project = null;
        Coordinates library = null;
        String to = null;
        String notes = null;
        String prRepo = null;
        boolean openPr = false;
        boolean showThinking = false;
        Path out = Path.of("upgrades");

        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            switch (a) {
                case "--project" -> project = path(value(args, ++i, a));
                case "--library" -> library = Coordinates.parse(value(args, ++i, a));
                case "--to" -> to = value(args, ++i, a);
                case "--max-rounds" -> settings = settings.withMaxRounds(Integer.parseInt(value(args, ++i, a)));
                case "--model" -> settings = settings.withModel(value(args, ++i, a));
                case "--build" -> settings = settings.withBuildCommand(value(args, ++i, a));
                case "--notes" -> notes = value(args, ++i, a);
                case "--no-notes" -> notes = "none";
                case "--out" -> out = path(value(args, ++i, a));
                case "--show-thinking" -> showThinking = true;
                case "--open-pr" -> openPr = true;
                case "--pr-repo" -> prRepo = value(args, ++i, a);
                case "-h", "--help" -> {
                    System.out.print(USAGE);
                    return;
                }
                default -> fail("Unknown option " + a);
            }
        }
        if (project == null || library == null) {
            fail("--project and --library are required.");
        }
        if (to == null) {
            to = new ReleaseNotesFetcher(settings).latestRelease(library);
            System.out.println("Newest release of " + library + " on Maven Central: " + to);
        }

        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path runDir = out.resolve(library.artifactId() + "-" + to.replaceAll("[^A-Za-z0-9._-]", "_") + "-" + stamp)
                .toAbsolutePath();
        OllamaClient model = new OllamaClient(settings, showThinking ? System.out::print : null);
        UpgradeAgent agent = new UpgradeAgent(settings, model,
                new CommandBuildRunner(settings.buildCommand(), settings.buildTimeoutSec()), System.out::println);

        UpgradeOutcome outcome = agent.run(new UpgradeRequest(project, library, to, runDir, notes, openPr, prRepo));
        System.exit(outcome.passed() || outcome.status() == UpgradeOutcome.Status.ALREADY_UP_TO_DATE ? 0 : 1);
    }

    /** Expands a leading ~, which the shell doesn't do inside -Dexec.args="...". */
    static Path path(String text) {
        if (text.equals("~") || text.startsWith("~/")) {
            return Path.of(System.getProperty("user.home") + text.substring(1));
        }
        return Path.of(text);
    }

    private static String value(String[] args, int i, String flag) {
        if (i >= args.length) {
            fail(flag + " needs a value.");
        }
        return args[i];
    }

    private static void fail(String message) {
        System.err.println(message);
        System.err.print(USAGE);
        System.exit(2);
    }
}
