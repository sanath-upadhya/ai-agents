package evals;

import evals.cases.BenchmarkCase;
import evals.cases.CaseLoader;
import evals.llm.ModelSettings;
import evals.llm.OllamaClient;
import evals.report.ReportWriter;
import evals.score.EvalResults;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Runs the same test PRs through several local models and scores their reviews.
 *
 * <pre>
 * mvn -q compile exec:java -Dexec.args="--models qwen3.8:27b,nemotron-cascade3 --runs 3"
 * </pre>
 *
 * Talks only to Ollama on localhost. Nothing is posted to GitHub.
 */
public final class EvalHarness {

    private EvalHarness() {
    }

    public static void main(String[] args) {
        try {
            Path report = run(args, System.getenv());
            if (report != null) {
                System.out.println("\nReport: " + report.toAbsolutePath());
            }
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            System.exit(2);
        } catch (IOException | UncheckedIOException e) {
            System.err.println("Stopped: " + e.getMessage());
            System.exit(1);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            System.exit(130);
        }
    }

    /** Runs the eval and returns the report's path, or null when only --help was asked for. */
    public static Path run(String[] args, Map<String, String> env) throws IOException, InterruptedException {
        Options options = Options.parse(args, env);
        if (options.help()) {
            System.out.println(Options.USAGE);
            return null;
        }
        ModelSettings settings = ModelSettings.from(env);
        if (options.noThink()) {
            settings = settings.withThink(false);
        }
        if (options.seed() != null) {
            settings = settings.withSeed(options.seed());
        }

        List<BenchmarkCase> cases = CaseLoader.loadAll(options.casesDir());
        if (!options.caseFilter().isEmpty()) {
            Set<String> wanted = Set.copyOf(options.caseFilter());
            List<String> unknown = options.caseFilter().stream()
                    .filter(id -> cases.stream().noneMatch(c -> c.id().equals(id))).toList();
            if (!unknown.isEmpty()) {
                throw new IllegalArgumentException("No test PR called " + String.join(", ", unknown)
                        + ". Folders in " + options.casesDir() + " are the names.");
            }
            cases.removeIf(c -> !wanted.contains(c.id()));
        }

        Path out = options.outDir() != null ? options.outDir()
                : Path.of("results", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")));
        System.err.printf("Comparing %s on %d test PRs, %d run(s) each. Results go to %s%n",
                String.join(", ", options.models()), cases.size(), options.runs(), out);

        EvalRunner runner = new EvalRunner(new OllamaClient(settings), settings, System.err::println,
                (run, answer) -> {
                    try {
                        ReportWriter.saveAnswer(out, run, answer);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
        EvalResults results = runner.run(cases, options.models(), options.runs(), options.tolerance(), !options.keepLoaded());
        ReportWriter.write(out, results, cases);
        return out.resolve("report.md");
    }
}
