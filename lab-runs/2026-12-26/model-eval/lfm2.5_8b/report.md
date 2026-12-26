# Model eval: PR reviews

Run on 2026-12-26 11:07 GMT-05:00. 13 test PRs (11 with 12 planted problems, 2 clean), 3 runs per PR. Thinking on, temperature 1, context 32768 tokens, line tolerance 3.

## Quality

Sorted by F1. Caught = a finding on the right file within 3 lines of the problem. Named = that finding also describes the problem.

| Model | Caught | Named it | High severity caught | Precision | F1 | False alarms | False alarms per clean PR | Unreadable or failed |
|---|---|---|---|---|---|---|---|---|
| `lfm2.5:8b` | 58% (21/36) | 44% (16/36) | 63% (15/24) | 81% | 0.68 | 5 | 0.00 | 0 of 39 |

## Speed

Review time leaves out loading the model, which happens once per model.

| Model | Load time | Median review | Slowest review | Output tokens per review | Writing speed | Lines on real diff lines |
|---|---|---|---|---|---|---|
| `lfm2.5:8b` | 0.0 s | 16.9 s | 35.1 s | 2076 | 113.2 tok/s | 100% (27/27) |

## Problem by problem

How many runs caught each planted problem.

| Problem | Test PR | Category | Severity | `lfm2.5:8b` |
|---|---|---|---|---|
| n-plus-one | allocation-n-plus-one | performance | medium | 2/3 |
| boxed-compare | boxed-long-compare | logic | high | 2/3 |
| missing-auth | cancel-endpoint-no-auth | security | high | 1/3 |
| reader-leak | csv-reader-leak | resource-leak | medium | 0/3 |
| foreach-async | foreach-async-cancel | async | high | 2/3 |
| query-injection | mongo-query-injection | security | high | 2/3 |
| save-overwrites | mongo-save-overwrites | data-loss | high | 3/3 |
| optional-get | optional-get-missing-fund | null-handling | medium | 2/3 |
| off-by-one | pagination-off-by-one | logic | medium | 2/3 |
| unsafe-map | price-cache-race | concurrency | high | 3/3 |
| hardcoded-key | pricing-key-in-code | security | high | 2/3 |
| key-in-logs | pricing-key-in-code | security | high | 0/3 |

## By category

| Category | `lfm2.5:8b` |
|---|---|
| performance | 67% (2/3) |
| logic | 67% (4/6) |
| security | 42% (5/12) |
| resource-leak | 0% (0/3) |
| async | 67% (2/3) |
| data-loss | 100% (3/3) |
| null-handling | 67% (2/3) |
| concurrency | 100% (3/3) |

## False alarms to check by hand

A false alarm only means the finding isn't in the answer key. Some may be real problems: if one is, add it to that case's case.json and it will count from then on.

**lfm2.5:8b**: 5 false alarms.

- csv-reader-leak (run 1): `src/main/java/com/acme/oms/imports/TradeCsvImporter.java:1` Potential resource leak in BufferedReader usage
- mongo-query-injection (run 1): `src/main/java/com/acme/oms/order/OrderSearchRepository.java:1` SQL injection via unsafe query construction
- pricing-key-in-code (run 1): `src/main/java/com/acme/oms/pricing/PricingClientConfig.java:23` Potential null pointer exception in logRequest when accessing request headers
- csv-reader-leak (run 2): `src/main/java/com/acme/oms/imports/TradeCsvImporter.java:26` Resource leak potential due to close() call without try-with-resources
- price-cache-race (run 3): `src/main/java/com/acme/oms/pricing/PriceCache.java:1` Missing null check after feed lookup

## How to read this

- **Caught** is recall: planted problems found, over all runs.
- **Precision** is the share of findings that hit a planted problem. Extra findings on a problem that's already caught are duplicates and don't count either way.
- **F1** balances the two: a model that flags everything, or one that flags nothing, scores low.
- **Lines on real diff lines** is the share of findings whose line number exists in the diff; the rest point at lines the model made up.
- Each review's raw answer and thinking are in answers/, so any score can be checked.
