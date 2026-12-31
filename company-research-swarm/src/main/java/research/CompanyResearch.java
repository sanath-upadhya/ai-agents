package research;

import research.controlplane.ControlPlaneEvents;
import research.llm.OllamaClient;
import research.model.Research;
import research.report.NotesFormatter;
import research.report.ResearchLog;
import research.search.SearchTool;
import research.search.SearchTools;
import research.web.PageFetcher;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The command line.
 *
 * <pre>
 *   mvn -q compile exec:java -Dexec.args="'Acme Ledger' --role 'Backend engineer'"
 * </pre>
 *
 * Prints the notes and saves them to notes/&lt;company&gt;_&lt;date&gt;.md, with the research log
 * (every page, fact, drop and the agents' thinking) next to them.
 */
public class CompanyResearch {

    static final String USAGE = """
            Usage: mvn -q compile exec:java -Dexec.args="'<company>' [options]"

            Options:
              --role "<role>"        the job you're interviewing for, so the planner adds a question about it
              --focus "<topic>"      something you especially want covered, e.g. "payments infrastructure"
              --url <address>        a page every search agent should read too, e.g. the company's careers page
                                     (repeat for more)
              --provider <name>      search tool: searxng (default), brave or ollama
              --model <name>         Ollama model for every agent this run
              --questions <n>        the most research questions the planner may make (default 6)
              --parallel <n>         search agents working at the same time (default 1)
              --show-thinking        print each agent's thinking live while it works
            """;

    public static void main(String[] args) throws Exception {
        Options options;
        try {
            options = Options.parse(args);
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage() + "\n\n" + USAGE);
            System.exit(2);
            return;
        }

        Settings settings = Settings.fromEnv();
        if (options.model != null) {
            settings = settings.withModel(options.model);
        }
        if (options.provider != null) {
            settings = settings.withSearchProvider(options.provider);
        }
        if (options.questions != null) {
            settings = settings.withMaxQuestions(options.questions);
        }
        if (options.parallel != null) {
            settings = settings.withParallel(options.parallel);
        }
        if (options.showThinking && settings.parallel() > 1) {
            System.err.println("--show-thinking needs one agent at a time, so --parallel is set to 1.");
            settings = settings.withParallel(1);
        }

        SearchTool search;
        try {
            search = SearchTools.fromSettings(settings);
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            System.exit(2);
            return;
        }

        if (!ollamaIsRunning(settings.ollamaUrl())) {
            System.err.println("Couldn't reach Ollama at " + settings.ollamaUrl() + ". Start the Ollama app (check with: ollama list) and try again.");
            System.exit(1);
            return;
        }

        OllamaClient model = new OllamaClient(settings, options.showThinking ? System.err::print : null);
        PageFetcher fetcher = new PageFetcher(settings.pageTimeoutSec(), settings.allowPrivateHosts());
        ControlPlaneEvents events = ControlPlaneEvents.fromEnv();
        ResearchSwarm swarm = new ResearchSwarm(settings, model, search, fetcher, System.err::println, events);

        System.err.println("Researching " + options.company + " with " + settings.model() + " and " + search.name()
                + " search. Everything the model reads stays on this Mac; only search queries and page requests go out.");
        Research research = swarm.run(options.company, options.role, options.focus, options.urls, LocalDate.now());

        String notes = NotesFormatter.format(research);
        System.out.println(notes);
        String base = slug(research.company()) + "_" + research.date();
        if (events.claimArtifact(null, "notes/" + base + ".md")) {
            Path saved = save(research, notes);
            System.err.println("Saved the notes to " + saved + " and the research log next to them.");
        } else {
            System.err.println("Not saving: notes/" + base
                    + ".md is already owned by another run in this tree.");
        }
        events.done("research complete");
    }

    /** A quick look before starting, so a run doesn't search the web for nothing. */
    static boolean ollamaIsRunning(String ollamaUrl) {
        try {
            HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            HttpRequest request = HttpRequest.newBuilder(URI.create(ollamaUrl.replaceAll("/+$", "") + "/api/tags"))
                    .timeout(Duration.ofSeconds(10)).GET().build();
            return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 200;
        } catch (IOException | IllegalArgumentException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    static Path save(Research research, String notes) throws IOException {
        Path dir = Path.of("notes");
        Files.createDirectories(dir);
        String base = slug(research.company()) + "_" + research.date();
        Path notesFile = dir.resolve(base + ".md");
        Files.writeString(notesFile, notes);
        Files.writeString(dir.resolve(base + "_log.md"), ResearchLog.format(research));
        return notesFile;
    }

    static String slug(String company) {
        String s = company.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        return s.isBlank() ? "company" : s;
    }

    /** The parsed command line. */
    static final class Options {
        String company;
        String role;
        String focus;
        String provider;
        String model;
        Integer questions;
        Integer parallel;
        boolean showThinking;
        final List<String> urls = new ArrayList<>();

        static Options parse(String[] args) {
            Options o = new Options();
            for (int i = 0; i < args.length; i++) {
                String a = args[i];
                switch (a) {
                    case "--role" -> o.role = value(args, ++i, a);
                    case "--focus" -> o.focus = value(args, ++i, a);
                    case "--url" -> o.urls.add(value(args, ++i, a));
                    case "--provider" -> o.provider = value(args, ++i, a);
                    case "--model" -> o.model = value(args, ++i, a);
                    case "--questions" -> o.questions = number(value(args, ++i, a), a);
                    case "--parallel" -> o.parallel = number(value(args, ++i, a), a);
                    case "--show-thinking" -> o.showThinking = true;
                    default -> {
                        if (a.startsWith("--")) {
                            throw new IllegalArgumentException("Unknown option " + a);
                        }
                        if (o.company != null) {
                            throw new IllegalArgumentException("Put the company name in quotes if it has spaces: '" + o.company + " " + a + "'");
                        }
                        o.company = a.strip();
                    }
                }
            }
            if (o.company == null || o.company.isBlank()) {
                throw new IllegalArgumentException("Name a company to research.");
            }
            return o;
        }

        private static String value(String[] args, int i, String flag) {
            if (i >= args.length || args[i].startsWith("--")) {
                throw new IllegalArgumentException(flag + " needs a value");
            }
            return args[i];
        }

        private static int number(String s, String flag) {
            try {
                return Integer.parseInt(s.strip());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(flag + " needs a number");
            }
        }
    }
}
