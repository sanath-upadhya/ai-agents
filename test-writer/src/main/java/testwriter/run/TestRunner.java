package testwriter.run;

import java.nio.file.Path;

/**
 * Runs one test class in a project. The real one runs Maven; the agent's tests use a fake,
 * so they don't spend 15 seconds per run.
 */
public interface TestRunner {

    /**
     * @param projectDir      the sandbox copy of the project
     * @param testClass       the test class to run, for example com.example.shop.PriceCalculatorGeneratedTest
     * @param classUnderTest  the class whose coverage to measure, for example com.example.shop.PriceCalculator
     */
    TestRunResult run(Path projectDir, String testClass, String classUnderTest);
}
