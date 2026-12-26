# Model eval: PR reviews

Run on 2026-12-26 09:17 GMT-05:00. 13 test PRs (11 with 12 planted problems, 2 clean), 1 run per PR. Thinking off, temperature 1, context 32768 tokens, line tolerance 3.

## Quality

Sorted by F1. Caught = a finding on the right file within 3 lines of the problem. Named = that finding also describes the problem.

| Model | Caught | Named it | High severity caught | Precision | F1 | False alarms | False alarms per clean PR | Unreadable or failed |
|---|---|---|---|---|---|---|---|---|
| `qwen3.8:27b` | 92% (11/12) | 92% (11/12) | 88% (7/8) | 69% | 0.79 | 5 | 1.00 | 0 of 13 |

## Speed

Review time leaves out loading the model, which happens once per model.

| Model | Load time | Median review | Slowest review | Output tokens per review | Writing speed | Lines on real diff lines |
|---|---|---|---|---|---|---|
| `qwen3.8:27b` | 5.2 s | 11.9 s | 24.0 s | 313 | 22.8 tok/s | 100% (21/21) |

## Problem by problem

How many runs caught each planted problem.

| Problem | Test PR | Category | Severity | `qwen3.8:27b` |
|---|---|---|---|---|
| n-plus-one | allocation-n-plus-one | performance | medium | yes |
| boxed-compare | boxed-long-compare | logic | high | yes |
| missing-auth | cancel-endpoint-no-auth | security | high | yes |
| reader-leak | csv-reader-leak | resource-leak | medium | yes |
| foreach-async | foreach-async-cancel | async | high | yes |
| query-injection | mongo-query-injection | security | high | yes |
| save-overwrites | mongo-save-overwrites | data-loss | high | yes |
| optional-get | optional-get-missing-fund | null-handling | medium | yes |
| off-by-one | pagination-off-by-one | logic | medium | yes |
| unsafe-map | price-cache-race | concurrency | high | yes |
| hardcoded-key | pricing-key-in-code | security | high | yes |
| key-in-logs | pricing-key-in-code | security | high | no |

## By category

| Category | `qwen3.8:27b` |
|---|---|
| performance | 100% (1/1) |
| logic | 100% (2/2) |
| security | 75% (3/4) |
| resource-leak | 100% (1/1) |
| async | 100% (1/1) |
| data-loss | 100% (1/1) |
| null-handling | 100% (1/1) |
| concurrency | 100% (1/1) |

## False alarms to check by hand

A false alarm only means the finding isn't in the answer key. Some may be real problems: if one is, add it to that case's case.json and it will count from then on.

**qwen3.8:27b**: 5 false alarms.

- clean-notional-format: `web/src/format/notional.ts:9` Hardcoded locale for currency formatting
- clean-notional-format: `web/src/format/notional.test.ts:13` Missing test for negative JPY
- csv-reader-leak: `src/main/java/com/acme/oms/imports/TradeCsvImporter.java:24` Empty lines passed to Trade.fromCsv
- pricing-key-in-code: `src/main/java/com/acme/oms/pricing/PricingClientConfig.java:23` API key logged at info level
- pricing-key-in-code: `src/main/java/com/acme/oms/pricing/PricingClientConfig.java:23` Interceptor logs before request is executed

## How to read this

- **Caught** is recall: planted problems found, over all runs.
- **Precision** is the share of findings that hit a planted problem. Extra findings on a problem that's already caught are duplicates and don't count either way.
- **F1** balances the two: a model that flags everything, or one that flags nothing, scores low.
- **Lines on real diff lines** is the share of findings whose line number exists in the diff; the rest point at lines the model made up.
- Each review's raw answer and thinking are in answers/, so any score can be checked.
- With one run per PR, a single lucky or unlucky answer moves the numbers a lot. Use --runs 3 or more before drawing conclusions.
