package evals;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * The command line. Run with --help to see it.
 *
 * @param caseFilter only these case ids, or empty for all
 * @param seed       fixed random seed, or null
 * @param noThink    turn the models' thinking off for this run
 * @param keepLoaded don't unload each model when it's done
 */
public record Options(List<String> models, int runs, Path casesDir, List<String> caseFilter, Path outDir,
                      int tolerance, Integer seed, boolean noThink, boolean keepLoaded, boolean help) {

    public static final String DEFAULT_MODELS = "qwen3.8:27b,nemotron-cascade3";

    public static final String USAGE = """
            Usage: mvn -q compile exec:java -Dexec.args="[options]"

              --models a,b,c   Ollama models to compare (default: EVAL_MODELS, else %s)
              --runs N         reviews per test PR per model (default 1; use 3+ for numbers you trust)
              --case id,id     only these test PRs (default: all in the cases folder)
              --cases DIR      folder of test PRs (default: cases)
              --out DIR        where results go (default: results/<date-time>)
              --tolerance N    lines a finding may be off and still catch a problem (default 3)
              --seed N         fixed random seed, so a run can be repeated
              --no-think       turn the models' thinking off
              --keep-loaded    don't unload each model after its reviews
              --help           show this
            """.formatted(DEFAULT_MODELS);

    public static Options parse(String[] args, Map<String, String> env) {
        List<String> models = split(env.getOrDefault("EVAL_MODELS", DEFAULT_MODELS));
        int runs = 1;
        Path cases = Path.of("cases");
        List<String> filter = new ArrayList<>();
        Path out = null;
        int tolerance = 3;
        Integer seed = null;
        boolean noThink = false, keepLoaded = false, help = false;

        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            switch (a) {
                case "--models" -> models = split(value(args, ++i, a));
                case "--runs" -> runs = positive(value(args, ++i, a), a);
                case "--case" -> filter.addAll(split(value(args, ++i, a)));
                case "--cases" -> cases = Path.of(value(args, ++i, a));
                case "--out" -> out = Path.of(value(args, ++i, a));
                case "--tolerance" -> tolerance = Integer.parseInt(value(args, ++i, a));
                case "--seed" -> seed = Integer.valueOf(value(args, ++i, a));
                case "--no-think" -> noThink = true;
                case "--keep-loaded" -> keepLoaded = true;
                case "--help", "-h" -> help = true;
                default -> throw new IllegalArgumentException("Unknown option " + a + "\n\n" + USAGE);
            }
        }
        if (models.isEmpty()) {
            throw new IllegalArgumentException("Give at least one model with --models");
        }
        if (tolerance < 0) {
            throw new IllegalArgumentException("--tolerance can't be negative");
        }
        return new Options(models, runs, cases, filter, out, tolerance, seed, noThink, keepLoaded, help);
    }

    private static String value(String[] args, int i, String flag) {
        if (i >= args.length || args[i].startsWith("--")) {
            throw new IllegalArgumentException(flag + " needs a value");
        }
        return args[i];
    }

    private static int positive(String v, String flag) {
        int n = Integer.parseInt(v);
        if (n < 1) {
            throw new IllegalArgumentException(flag + " must be at least 1");
        }
        return n;
    }

    private static List<String> split(String s) {
        return Arrays.stream(s.split(",")).map(String::strip).filter(x -> !x.isEmpty()).distinct().toList();
    }
}
