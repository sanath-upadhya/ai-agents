## Tests for PriceCalculator

**Result: passing, all 19 tests passed**

Coverage of PriceCalculator: lines 100% (21/21), branches 100% (12/12).

Test file: `~/Desktop/Claude Code Projects/ai-agents/test-writer/runs/PriceCalculator_20261226-150838/PriceCalculatorGeneratedTest.java`

### The agent's summary

Wrote JUnit 5 tests for PriceCalculator covering subtotal calculation, coupon application with discount thresholds and non-negative clamping, shipping fees for domestic orders at/free threshold and international regions, and complete order totals. Tests cover normal cases, edge cases (empty, zero, boundaries), and error conditions. All tests pass with full line and branch coverage.

### How it went

| Run | Result | Maven time |
|---|---|---|
| 1 | the test file didn't compile (2 errors) | 0 s |
| 2 | 2 of 19 tests failed: testShippingFeeDomesticAboveThreshold, testOrderTotalRounding | 1 s |
| 3 | 1 of 19 tests failed: testShippingFeeDomesticAboveThreshold | 1 s |
| 4 | all 19 tests passed | 1 s |

11 model replies, 5 versions of the file saved. Model: qwen3.5:9b, 4 min 48 s thinking and writing.
