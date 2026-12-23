package testwriter.run;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import testwriter.Settings;
import testwriter.project.Sandbox;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Real Maven on a copy of the sample project: a test file that doesn't compile. Skipped without Maven. */
class MavenTestRunnerTest {

    @TempDir
    Path tmp;

    @BeforeAll
    static void needsMaven() {
        boolean found;
        try {
            Process p = new ProcessBuilder("mvn", "-v").redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            found = p.waitFor() == 0;
        } catch (Exception e) {
            found = false;
        }
        assumeTrue(found, "Maven isn't on the PATH");
    }

    @Test
    void reportsCompileErrorsWithTheirLine() throws Exception {
        Sandbox sandbox = Sandbox.copyOf(Path.of("sample-project"), tmp.resolve("p"));
        sandbox.write(Path.of("src/test/java/com/example/shop/PriceCalculatorGeneratedTest.java"), """
                package com.example.shop;

                import org.junit.jupiter.api.Test;
                import static org.junit.jupiter.api.Assertions.assertEquals;

                class PriceCalculatorGeneratedTest {
                    @Test
                    void usesAMethodThatDoesNotExist() {
                        assertEquals(1, new PriceCalculator().itemCount(java.util.List.of()));
                    }
                }
                """);
        TestRunResult r = new MavenTestRunner(Settings.defaults())
                .run(sandbox.root(), "com.example.shop.PriceCalculatorGeneratedTest", "com.example.shop.PriceCalculator");

        assertEquals(TestRunResult.Status.COMPILE_ERROR, r.status(), r.outputTail());
        assertTrue(r.compileErrors().get(0).startsWith("src/test/java/com/example/shop/PriceCalculatorGeneratedTest.java:9: cannot find symbol"),
                r.compileErrors().toString());
        assertTrue(r.tests().isEmpty());
    }

    @Test
    void buildsTheRightMavenCommand() {
        List<String> cmd = new MavenTestRunner(Settings.defaults()).command("a.FooGeneratedTest");
        assertEquals(List.of("mvn", "-B", "--no-transfer-progress",
                "org.jacoco:jacoco-maven-plugin:0.8.13:prepare-agent", "test", "org.jacoco:jacoco-maven-plugin:0.8.13:report",
                "-Dtest=a.FooGeneratedTest", "-Dmaven.test.failure.ignore=true", "-Dsurefire.failIfNoSpecifiedTests=false"), cmd);
        assertEquals("test", new MavenTestRunner(Settings.defaults().withCoverage(false)).command("a.B").get(3));
        assertTrue(Files.exists(Path.of("sample-project/pom.xml")));
    }
}
