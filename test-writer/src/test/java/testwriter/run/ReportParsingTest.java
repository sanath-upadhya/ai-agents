package testwriter.run;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Reading Surefire, JaCoCo and Maven output, using real reports captured from the sample project. */
class ReportParsingTest {

    private static final String TEST_CLASS = "com.example.shop.PriceCalculatorGeneratedTest";

    @TempDir
    Path project;

    private void put(String resource, String target) throws Exception {
        Path dest = project.resolve(target);
        Files.createDirectories(dest.getParent());
        try (InputStream in = getClass().getResourceAsStream(resource)) {
            Files.copy(in, dest);
        }
    }

    @Test
    void readsPassesAndFailuresWithAShortTrace() throws Exception {
        put("/reports/surefire.xml", "target/surefire-reports/TEST-" + TEST_CLASS + ".xml");
        List<TestCaseResult> tests = SurefireReport.read(project, TEST_CLASS);

        assertEquals(3, tests.size());
        TestCaseResult threshold = tests.stream().filter(t -> t.name().equals("freeAtThreshold")).findFirst().orElseThrow();
        assertEquals(TestCaseResult.Outcome.FAILED, threshold.outcome());
        assertEquals("expected: <0.00> but was: <5.99>", threshold.message());
        // Only our own frames, not JUnit's or Java's.
        assertEquals("at com.example.shop.PriceCalculatorGeneratedTest.freeAtThreshold(PriceCalculatorGeneratedTest.java:9)", threshold.trace());
        assertEquals(1, tests.stream().filter(t -> t.outcome() == TestCaseResult.Outcome.PASSED).count());
    }

    @Test
    void noReportMeansTheTestsNeverRan() throws Exception {
        assertNull(SurefireReport.read(project, TEST_CLASS));
    }

    @Test
    void readsCoverageOfJustTheClassUnderTest() throws Exception {
        put("/reports/jacoco.xml", "target/site/jacoco/jacoco.xml");
        Coverage c = JacocoReport.read(project, "com.example.shop.PriceCalculator");

        assertEquals(9, c.linesCovered());
        assertEquals(21, c.linesTotal());
        assertEquals(4, c.branchesCovered());
        assertEquals(12, c.branchesTotal());
        assertTrue(c.missedLines().containsAll(List.of(43, 44, 46, 47, 48, 49, 72, 73)), "applyCoupon and orderTotal never ran: " + c.missedLines());
        assertEquals(43, c.linePercent());
        assertNull(JacocoReport.read(project, "com.example.shop.NoSuchClass"));
    }

    @Test
    void readsCompileErrorsWithRelativePathsAndDetail() {
        Path root = Path.of("/work/project");
        String output = """
                [INFO] Compiling 1 source file
                [ERROR] COMPILATION ERROR :
                [ERROR] /work/project/src/test/java/com/example/shop/PriceCalculatorGeneratedTest.java:[14,20] cannot find symbol
                [ERROR]   symbol:   method total(java.util.List<java.lang.Object>)
                [ERROR]   location: variable calculator of type com.example.shop.PriceCalculator
                [ERROR] /work/project/src/test/java/com/example/shop/PriceCalculatorGeneratedTest.java:[20,5] ';' expected
                [INFO] BUILD FAILURE
                [ERROR] /work/project/src/test/java/com/example/shop/PriceCalculatorGeneratedTest.java:[20,5] ';' expected
                [ERROR] Re-run Maven using the -X switch to enable full debug logging.
                """;
        List<String> errors = MavenOutput.compileErrors(output, root);

        assertEquals(2, errors.size(), "the repeated error is listed once");
        assertEquals("src/test/java/com/example/shop/PriceCalculatorGeneratedTest.java:14: cannot find symbol "
                + "(symbol: method total(java.util.List<java.lang.Object>)) "
                + "(location: variable calculator of type com.example.shop.PriceCalculator)", errors.get(0));
        assertTrue(errors.get(1).endsWith(":20: ';' expected"));
        assertTrue(!MavenOutput.tail(output, 5).contains("Re-run Maven"));
    }
}
