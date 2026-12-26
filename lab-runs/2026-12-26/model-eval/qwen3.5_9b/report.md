# Model eval: PR reviews

Run on 2026-12-26 10:24 GMT-05:00. 13 test PRs (11 with 12 planted problems, 2 clean), 3 runs per PR. Thinking on, temperature 1, context 32768 tokens, line tolerance 3.

## Quality

Sorted by F1. Caught = a finding on the right file within 3 lines of the problem. Named = that finding also describes the problem.

| Model | Caught | Named it | High severity caught | Precision | F1 | False alarms | False alarms per clean PR | Unreadable or failed |
|---|---|---|---|---|---|---|---|---|
| `qwen3.5:9b` | 92% (33/36) | 89% (32/36) | 100% (24/24) | 85% | 0.88 | 6 | 0.50 | 0 of 39 |

## Speed

Review time leaves out loading the model, which happens once per model.

| Model | Load time | Median review | Slowest review | Output tokens per review | Writing speed | Lines on real diff lines |
|---|---|---|---|---|---|---|
| `qwen3.5:9b` | 0.0 s | 24.0 s | 679.6 s | 2498 | 38.1 tok/s | 100% (60/60) |

## Problem by problem

How many runs caught each planted problem.

| Problem | Test PR | Category | Severity | `qwen3.5:9b` |
|---|---|---|---|---|
| n-plus-one | allocation-n-plus-one | performance | medium | 3/3 |
| boxed-compare | boxed-long-compare | logic | high | 3/3 |
| missing-auth | cancel-endpoint-no-auth | security | high | 3/3 |
| reader-leak | csv-reader-leak | resource-leak | medium | 0/3 |
| foreach-async | foreach-async-cancel | async | high | 3/3 |
| query-injection | mongo-query-injection | security | high | 3/3 |
| save-overwrites | mongo-save-overwrites | data-loss | high | 3/3 |
| optional-get | optional-get-missing-fund | null-handling | medium | 3/3 |
| off-by-one | pagination-off-by-one | logic | medium | 3/3 |
| unsafe-map | price-cache-race | concurrency | high | 3/3 |
| hardcoded-key | pricing-key-in-code | security | high | 3/3 |
| key-in-logs | pricing-key-in-code | security | high | 3/3 |

## By category

| Category | `qwen3.5:9b` |
|---|---|
| performance | 100% (3/3) |
| logic | 100% (6/6) |
| security | 100% (12/12) |
| resource-leak | 0% (0/3) |
| async | 100% (3/3) |
| data-loss | 100% (3/3) |
| null-handling | 100% (3/3) |
| concurrency | 100% (3/3) |

## False alarms to check by hand

A false alarm only means the finding isn't in the answer key. Some may be real problems: if one is, add it to that case's case.json and it will count from then on.

**qwen3.5:9b**: 6 false alarms.

- csv-reader-leak (run 1): `src/main/java/com/acme/oms/imports/TradeCsvImporter.java:24` Resource leak on loop exception
- clean-extract-validation (run 2): `src/main/java/com/acme/oms/order/OrderBookingService.java:23` Possible NullPointerException if getQuantity() returns null
- clean-notional-format (run 2): `web/src/format/notional.ts:12` No validation for invalid currency codes at runtime
- clean-notional-format (run 2): `web/src/format/notional.ts:6` No NaN validation for input value
- csv-reader-leak (run 2): `src/main/java/com/acme/oms/imports/TradeCsvImporter.java:26` Resource leak on exception in parsing loop
- csv-reader-leak (run 3): `src/main/java/com/acme/oms/imports/TradeCsvImporter.java:26` BufferedReader not closed on exception

## How to read this

- **Caught** is recall: planted problems found, over all runs.
- **Precision** is the share of findings that hit a planted problem. Extra findings on a problem that's already caught are duplicates and don't count either way.
- **F1** balances the two: a model that flags everything, or one that flags nothing, scores low.
- **Lines on real diff lines** is the share of findings whose line number exists in the diff; the rest point at lines the model made up.
- Each review's raw answer and thinking are in answers/, so any score can be checked.
