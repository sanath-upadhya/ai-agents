package upgrader;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import upgrader.fix.Edit;
import upgrader.fix.EditApplier;
import upgrader.fix.EditResult;
import upgrader.pom.Coordinates;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EditApplierTest {

    @TempDir
    Path project;
    EditApplier applier;

    static final String MAIN = "src/main/java/demo/Order.java";
    static final String TEST = "src/test/java/demo/OrderTest.java";

    @BeforeEach
    void setUp() throws IOException {
        write("pom.xml", """
                <project>
                  <properties><guava.version>33.8.0-jre</guava.version></properties>
                  <dependencies>
                    <dependency><groupId>com.google.guava</groupId><artifactId>guava</artifactId><version>${guava.version}</version></dependency>
                  </dependencies>
                </project>
                """);
        write(MAIN, """
                package demo;

                import com.google.common.base.Objects;

                class Order {
                    String desk(String d) {
                        return Objects.firstNonNull(d, "UNASSIGNED");
                    }
                }
                """);
        write(TEST, """
                package demo;

                class OrderTest {
                    @Test
                    void one() { assertEquals("UNASSIGNED", new Order().desk(null)); }

                    @Test
                    void two() { assertEquals("x", new Order().desk("x")); }
                }
                """);
        applier = new EditApplier(project, new Coordinates("com.google.guava", "guava"), "33.8.0-jre");
    }

    private void write(String path, String text) throws IOException {
        Files.createDirectories(project.resolve(path).getParent());
        Files.writeString(project.resolve(path), text);
    }

    private String read(String path) throws IOException {
        return Files.readString(project.resolve(path));
    }

    @Test
    void appliesARealFix() throws IOException {
        EditResult r = applier.apply(List.of(
                new Edit(MAIN, "import com.google.common.base.Objects;", "import com.google.common.base.MoreObjects;", "moved"),
                new Edit(MAIN, "Objects.firstNonNull(d,", "MoreObjects.firstNonNull(d,", "moved")));
        assertEquals(2, r.applied().size(), r.rejected().toString());
        assertTrue(read(MAIN).contains("MoreObjects.firstNonNull(d, \"UNASSIGNED\")"));
        assertTrue(r.checkByHand().isEmpty(), "main code changes don't need a second look");
    }

    @Test
    void forgivesLineNumbersAndIndentationCopiedFromThePrompt() throws IOException {
        EditResult r = applier.apply(List.of(new Edit(MAIN,
                "  7|         return Objects.firstNonNull(d, \"UNASSIGNED\");",
                "  7|         return d == null ? \"UNASSIGNED\" : d;", "")));
        assertEquals(1, r.applied().size(), r.rejected().toString());
        assertTrue(read(MAIN).contains("        return d == null ? \"UNASSIGNED\" : d;"), read(MAIN));

        r = applier.apply(List.of(new Edit(MAIN, "class Order {\nString desk(String d) {", "class Order {\n    String desk(String value) {", "")));
        assertEquals(1, r.applied().size(), "matches ignoring indentation: " + r.rejected());
    }

    @Test
    void refusesTextThatIsMissingOrAppearsTwice() throws IOException {
        EditResult r = applier.apply(List.of(
                new Edit(MAIN, "Objects.toStringHelper(this)", "x", ""),
                new Edit(TEST, "@Test", "@Test", "")));
        assertEquals(0, r.applied().size());
        assertTrue(r.rejected().get(0).reason().startsWith("not found"), r.rejected().get(0).reason());
        assertTrue(r.rejected().get(1).reason().contains("more than once"), r.rejected().get(1).reason());
    }

    @Test
    void refusesFilesOutsideTheProjectOrOutsideSrc() throws IOException {
        write("target/classes/demo/Gen.java", "x");
        write("README.md", "x");
        EditResult r = applier.apply(List.of(
                new Edit("../../etc/passwd", "root", "x", ""),
                new Edit("target/classes/demo/Gen.java", "x", "y", ""),
                new Edit("README.md", "x", "y", ""),
                new Edit("src/main/java/demo/New.java", "x", "y", "")));
        assertEquals(0, r.applied().size());
        List<String> reasons = r.rejected().stream().map(EditResult.Rejected::reason).toList();
        assertTrue(reasons.get(0).contains("outside the project"), reasons.get(0));
        assertTrue(reasons.get(1).contains("build output"), reasons.get(1));
        assertTrue(reasons.get(2).contains("src/"), reasons.get(2));
        assertTrue(reasons.get(3).contains("doesn't exist"), reasons.get(3));
    }

    @Test
    void wontLetTheModelDeleteOrDisableATest() throws IOException {
        String before = read(TEST);
        EditResult deleted = applier.apply(List.of(new Edit(TEST,
                "    @Test\n    void one() { assertEquals(\"UNASSIGNED\", new Order().desk(null)); }\n", "", "flaky")));
        EditResult disabled = applier.apply(List.of(new Edit(TEST,
                "    @Test\n    void two()", "    @Disabled\n    @Test\n    void two()", "")));
        assertEquals(0, deleted.applied().size());
        assertTrue(deleted.rejected().get(0).reason().contains("removes a test"));
        assertTrue(disabled.rejected().get(0).reason().contains("disables a test"));
        assertEquals(before, read(TEST), "the test file is untouched");
    }

    @Test
    void wontLetTheModelUndoTheUpgradeOrSkipTests() throws IOException {
        String before = read("pom.xml");
        EditResult downgrade = applier.apply(List.of(new Edit("pom.xml",
                "<guava.version>33.8.0-jre</guava.version>", "<guava.version>17.0</guava.version>", "")));
        EditResult skip = applier.apply(List.of(new Edit("pom.xml",
                "<properties>", "<properties><maven.test.skip>true</maven.test.skip>", "")));
        assertTrue(downgrade.rejected().get(0).reason().contains("away from 33.8.0-jre"), downgrade.rejected().toString());
        assertTrue(skip.rejected().get(0).reason().contains("skip or ignore tests"), skip.rejected().toString());
        assertEquals(before, read("pom.xml"));
    }

    @Test
    void allowedTestAndPomChangesGoOnTheCheckByHandList() throws IOException {
        EditResult r = applier.apply(List.of(
                new Edit(TEST, "assertEquals(\"x\", new Order().desk(\"x\"));", "new Order().desk(\"x\");", ""),
                new Edit("pom.xml", "</dependencies>", "  <dependency><groupId>x</groupId><artifactId>y</artifactId><version>1</version></dependency>\n  </dependencies>", "")));
        assertEquals(2, r.applied().size(), r.rejected().toString());
        assertEquals(2, r.checkByHand().size());
        assertTrue(r.checkByHand().get(0).contains("fewer assertions"), r.checkByHand().get(0));
        assertTrue(r.checkByHand().get(1).startsWith("pom.xml"), r.checkByHand().get(1));
    }
}
