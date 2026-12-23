package testwriter.agent;

import org.junit.jupiter.api.Test;
import testwriter.project.TargetClass;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TestFileGuardTest {

    private final TargetClass target = TargetClass.parse("com.example.shop.PriceCalculator");
    private final TestFileGuard guard = new TestFileGuard(target, 3);

    /** A file that passes every check, with {@code extra} pasted in as one more test. */
    static String file(String extra) {
        return """
                package com.example.shop;

                import org.junit.jupiter.api.Test;
                import static org.junit.jupiter.api.Assertions.*;

                class PriceCalculatorGeneratedTest {
                    // Comments may say anything: @Disabled, Thread.sleep, assumeTrue(...).
                    @Test
                    void one() {
                        assertEquals(2, 1 + 1, "never use @Disabled");
                    }

                    @Test
                    void two() {
                        assertThrows(IllegalArgumentException.class, () -> new PriceCalculator().subtotal(null));
                    }

                    @Test
                    void three() {
                        assertTrue(new PriceCalculator() != null);
                    }
                %s
                }
                """.formatted(extra);
    }

    private List<String> problems(String source) {
        return guard.check(source).problems();
    }

    @Test
    void acceptsAGoodFileAndListsItsTests() {
        TestFileGuard.Verdict v = guard.check(file(""));
        assertTrue(v.ok(), v.problems().toString());
        assertEquals(List.of("one", "two", "three"), v.testNames());
    }

    @Test
    void refusesSkippingOrDisablingTests() {
        assertFalse(problems(file("@org.junit.jupiter.api.Disabled @Test void four() { assertEquals(2, 2 + 0); }")).isEmpty());
        assertFalse(problems(file("@Test void four() { org.junit.jupiter.api.Assumptions.assumeTrue(false); assertEquals(2, 2 + 0); }")).isEmpty());
        assertFalse(problems(file("@Test void four() { assumeTrue(false); assertEquals(2, 2 + 0); }")).isEmpty());
    }

    @Test
    void refusesHidingFailures() {
        String swallow = "@Test void four() { try { assertEquals(1, 2 - 0); } catch (AssertionError e) { } }";
        assertTrue(problems(file(swallow)).stream().anyMatch(p -> p.contains("AssertionError")));
        assertFalse(problems(file("@Test void four() { try { assertEquals(1, 2 - 0); } catch (Exception | Error e) { } }")).isEmpty());
    }

    @Test
    void refusesTestsThatCheckNothing() {
        assertTrue(problems(file("@Test void four() { new PriceCalculator(); }")).contains(
                "Test four has no assertion. Every test must check something (assertEquals, assertThrows...)."));
        assertFalse(problems(file("@Test void four() { assertTrue(true); }")).isEmpty());
        assertFalse(problems(file("@Test void four() { int x = 3; assertEquals(x, x); }")).isEmpty());
    }

    @Test
    void refusesTheWrongPackageClassOrTooFewTests() {
        assertFalse(problems(file("").replace("package com.example.shop;", "package com.other;")).isEmpty());
        assertFalse(problems(file("").replace("class PriceCalculatorGeneratedTest", "class SomethingElse")).isEmpty());
        assertTrue(new TestFileGuard(target, 5).check(file("")).problems().contains("Write at least 5 tests; this file has 3."));
    }

    @Test
    void refusesMockingTheClassUnderTest() {
        assertFalse(problems(file("@Test void four() { PriceCalculator c = org.mockito.Mockito.mock(PriceCalculator.class); assertEquals(2, 2 + 0); }")).isEmpty());
        assertFalse(problems(file("@org.mockito.Mock private PriceCalculator calc;")).isEmpty());
    }

    @Test
    void refusesRiskyCode() {
        for (String risky : List.of(
                "new ProcessBuilder(\"rm\").start();",
                "Runtime.getRuntime().exec(\"ls\");",
                "java.nio.file.Files.delete(java.nio.file.Path.of(\"x\"));",
                "new java.net.Socket(\"example.com\", 80);",
                "PriceCalculator.class.getDeclaredMethod(\"cents\").setAccessible(true);",
                "Thread.sleep(1000);")) {
            assertFalse(problems(file("@Test void four() throws Exception { " + risky + " assertEquals(2, 2 + 0); }")).isEmpty(), risky);
        }
    }

    @Test
    void addsAndStripsTheProgramsOwnBugMarker() {
        String disabled = TestFileGuard.disableForBug(file(""), "two", "PriceCalculator", "Javadoc says \"at or above\" 50");
        assertTrue(disabled.contains("    @org.junit.jupiter.api.Disabled(\"Suspected bug in PriceCalculator: Javadoc says 'at or above' 50\")\n    @Test\n    void two()"));
        assertEquals(file(""), TestFileGuard.stripBugMarkers(disabled));
        assertEquals(file(""), TestFileGuard.disableForBug(file(""), "noSuchTest", "PriceCalculator", "x"));
    }
}
