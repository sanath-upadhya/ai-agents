package testwriter.project;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The class the agent writes tests for, and where its test file goes.
 *
 * The test is always named {@code <Class>GeneratedTest}, so it never clashes with a test
 * you wrote by hand.
 *
 * @param packageName  for example "com.example.shop" ("" for the default package)
 * @param simpleName   for example "PriceCalculator"
 */
public record TargetClass(String packageName, String simpleName) {

    public static final String TEST_SUFFIX = "GeneratedTest";

    /**
     * Accepts a class name ({@code com.example.shop.PriceCalculator}) or a source path
     * ({@code src/main/java/com/example/shop/PriceCalculator.java}).
     */
    public static TargetClass parse(String nameOrPath) {
        String s = nameOrPath.strip().replace('\\', '/');
        if (s.endsWith(".java")) {
            s = s.substring(0, s.length() - ".java".length());
            int src = s.indexOf("src/main/java/");
            if (src >= 0) {
                s = s.substring(src + "src/main/java/".length());
            }
            s = s.replace('/', '.');
        }
        if (!s.matches("([A-Za-z_$][\\w$]*\\.)*[A-Za-z_$][\\w$]*")) {
            throw new IllegalArgumentException("'" + nameOrPath + "' isn't a Java class name or a .java path under src/main/java");
        }
        int dot = s.lastIndexOf('.');
        return dot < 0 ? new TargetClass("", s) : new TargetClass(s.substring(0, dot), s.substring(dot + 1));
    }

    public String qualifiedName() {
        return packageName.isEmpty() ? simpleName : packageName + "." + simpleName;
    }

    public String testSimpleName() {
        return simpleName + TEST_SUFFIX;
    }

    public String testQualifiedName() {
        return packageName.isEmpty() ? testSimpleName() : packageName + "." + testSimpleName();
    }

    private String packagePath() {
        return packageName.isEmpty() ? "" : packageName.replace('.', '/') + "/";
    }

    /** Where the class's source is, relative to the project folder. */
    public Path sourcePath() {
        return Path.of("src/main/java/" + packagePath() + simpleName + ".java");
    }

    /** Where the generated test goes, relative to the project folder. */
    public Path testPath() {
        return Path.of("src/test/java/" + packagePath() + testSimpleName() + ".java");
    }

    /** A test someone already wrote by hand for this class, if there is one, or null. */
    public Path existingHandWrittenTest(Path projectDir) {
        for (String name : new String[]{simpleName + "Test", simpleName + "Tests", "Test" + simpleName}) {
            Path p = Path.of("src/test/java/" + packagePath() + name + ".java");
            if (Files.isRegularFile(projectDir.resolve(p))) {
                return p;
            }
        }
        return null;
    }
}
