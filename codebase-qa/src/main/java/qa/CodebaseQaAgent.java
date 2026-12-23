package qa;

import qa.agent.Answer;
import qa.agent.QaAgent;
import qa.index.CodeIndex;
import qa.index.IndexStore;
import qa.index.Indexer;
import qa.llm.Embedder;
import qa.llm.OllamaClient;
import qa.search.Hit;
import qa.search.HybridSearch;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Answers questions about a codebase on your own Mac.
 *
 * <pre>
 *   index  &lt;folder&gt;                build or update the index
 *   search &lt;folder&gt; &lt;words&gt;        show what retrieval finds, no model needed
 *   ask    &lt;folder&gt; &lt;question&gt;     answer one question
 *   chat   &lt;folder&gt;                ask questions one after another
 * </pre>
 * Options: --model NAME (answering model for this run), --rebuild (re-index from scratch),
 * --top N (results for search).
 *
 * Progress goes to stderr and the answer to stdout, so {@code ask ... > answer.md} saves just the answer.
 */
public final class CodebaseQaAgent {

    private static final String USAGE = """
            Usage:
              index  <folder>              build or update the index for a folder
              search <folder> <words...>   show the pieces of code retrieval finds (no answering model needed)
              ask    <folder> <question>   answer one question with file and line links
              chat   <folder>              ask questions one after another (empty line or 'exit' to stop)

            Options: --model NAME   answering model for this run (default: QA_MODEL or qwen3.8:27b)
                     --rebuild      throw the saved index away and index from scratch
                     --top N        how many results 'search' shows (default 8)

            Example:
              mvn -q compile exec:java -Dexec.args="ask ~/code/my-repo 'Where is login handled?'"
            """;

    public static void main(String[] args) {
        System.exit(run(args, Settings.fromEnv(), System.out, System.err));
    }

    static int run(String[] args, Settings settings, PrintStream out, PrintStream err) {
        List<String> words = new ArrayList<>();
        boolean rebuild = false;
        int top = 8;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--rebuild" -> rebuild = true;
                case "--model" -> {
                    if (i + 1 >= args.length) {
                        err.println("--model needs a model name.");
                        return 2;
                    }
                    settings = settings.withModel(args[++i]);
                }
                case "--top" -> {
                    if (i + 1 >= args.length) {
                        err.println("--top needs a number.");
                        return 2;
                    }
                    top = Integer.parseInt(args[++i]);
                }
                case "-h", "--help" -> {
                    out.print(USAGE);
                    return 0;
                }
                default -> words.add(args[i]);
            }
        }
        if (words.size() < 2) {
            err.print(USAGE);
            return 2;
        }
        String command = words.get(0);
        Path folder = Path.of(expandHome(words.get(1)));
        String rest = String.join(" ", words.subList(2, words.size())).strip();

        try {
            OllamaClient ollama = new OllamaClient(settings);
            Embedder embedder = settings.keywordOnly() ? null : ollama;
            CodeIndex index = index(folder, settings, embedder, rebuild, err);
            HybridSearch search = new HybridSearch(index, embedder, settings.queryPrefix(), err::println);

            switch (command) {
                case "index" -> {
                    return 0;
                }
                case "search" -> {
                    if (rest.isEmpty()) {
                        err.println("search needs some words to look for.");
                        return 2;
                    }
                    List<Hit> hits = search.search(rest, top);
                    if (hits.isEmpty()) {
                        out.println("No matches.");
                    }
                    for (Hit h : hits) {
                        out.println(h.chunk().location() + (h.chunk().symbol().isEmpty() ? "" : "  " + h.chunk().symbol())
                                + "  [" + h.foundBy() + "]");
                    }
                    return 0;
                }
                case "ask" -> {
                    if (rest.isEmpty()) {
                        err.println("ask needs a question.");
                        return 2;
                    }
                    QaAgent agent = new QaAgent(ollama, index, search, settings.maxSteps(), settings.seedResults(), err::println);
                    err.println("Asking " + settings.model() + "...");
                    out.print(agent.ask(rest).render());
                    return 0;
                }
                case "chat" -> {
                    QaAgent agent = new QaAgent(ollama, index, search, settings.maxSteps(), settings.seedResults(), err::println);
                    return chat(agent, settings.model(), out, err);
                }
                default -> {
                    err.println("Unknown command '" + command + "'.\n");
                    err.print(USAGE);
                    return 2;
                }
            }
        } catch (IOException e) {
            err.println("Error: " + e.getMessage());
            return 1;
        } catch (NumberFormatException e) {
            err.println("Error: a number setting isn't a number (" + e.getMessage() + ").");
            return 2;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return 1;
        }
    }

    private static CodeIndex index(Path folder, Settings settings, Embedder embedder, boolean rebuild, PrintStream err)
            throws IOException, InterruptedException {
        err.println("Indexing " + folder.toAbsolutePath().normalize()
                + (embedder == null ? " (keywords only)" : " with " + settings.embedModel()) + "...");
        Indexer indexer = new Indexer(new IndexStore(settings.indexDir()), embedder, settings.embedModel(),
                settings.documentPrefix(), settings.embedBatch(), settings.maxFileKb(), err::println);
        Indexer.Result result = indexer.refresh(folder, rebuild);
        Indexer.Stats s = result.stats();
        err.println("  " + s.files() + " files, " + s.totalChunks() + " pieces"
                + (s.changedAnything() ? " (" + s.changedFiles() + " new or changed, " + s.removedFiles() + " removed)" : " (no changes)"));
        if (s.files() == 0) {
            throw new IOException("Found no files to index in " + folder + ".");
        }
        return result.index();
    }

    private static int chat(QaAgent agent, String model, PrintStream out, PrintStream err) throws InterruptedException {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        err.println("Ask about the code (empty line or 'exit' to stop). Answering model: " + model);
        while (true) {
            err.print("\n> ");
            err.flush();
            String line;
            try {
                line = in.readLine();
            } catch (IOException e) {
                return 1;
            }
            if (line == null || line.isBlank() || line.strip().equalsIgnoreCase("exit")) {
                return 0;
            }
            try {
                Answer answer = agent.ask(line.strip());
                out.println();
                out.print(answer.render());
                out.flush();
            } catch (IOException e) {
                err.println("Error: " + e.getMessage());
            }
        }
    }

    static String expandHome(String path) {
        if (path.equals("~") || path.startsWith("~/")) {
            return System.getProperty("user.home") + path.substring(1);
        }
        return path;
    }

    private CodebaseQaAgent() {
    }
}
