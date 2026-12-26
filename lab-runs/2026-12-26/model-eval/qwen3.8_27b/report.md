# Model eval: PR reviews

Run on 2026-12-26 08:40 GMT-05:00. 13 test PRs (11 with 12 planted problems, 2 clean), 3 runs per PR. Thinking on, temperature 1, context 32768 tokens, line tolerance 3.

## Quality

Sorted by F1. Caught = a finding on the right file within 3 lines of the problem. Named = that finding also describes the problem.

| Model | Caught | Named it | High severity caught | Precision | F1 | False alarms | False alarms per clean PR | Unreadable or failed |
|---|---|---|---|---|---|---|---|---|
| `qwen3.8:27b` | 100% (36/36) | 100% (36/36) | 100% (24/24) | 84% | 0.91 | 7 | 0.33 | 0 of 39 |

## Speed

Review time leaves out loading the model, which happens once per model.

| Model | Load time | Median review | Slowest review | Output tokens per review | Writing speed | Lines on real diff lines |
|---|---|---|---|---|---|---|
| `qwen3.8:27b` | 0.0 s | 54.4 s | 92.8 s | 1173 | 20.8 tok/s | 100% (80/80) |

## Problem by problem

How many runs caught each planted problem.

| Problem | Test PR | Category | Severity | `qwen3.8:27b` |
|---|---|---|---|---|
| n-plus-one | allocation-n-plus-one | performance | medium | 3/3 |
| boxed-compare | boxed-long-compare | logic | high | 3/3 |
| missing-auth | cancel-endpoint-no-auth | security | high | 3/3 |
| reader-leak | csv-reader-leak | resource-leak | medium | 3/3 |
| foreach-async | foreach-async-cancel | async | high | 3/3 |
| query-injection | mongo-query-injection | security | high | 3/3 |
| save-overwrites | mongo-save-overwrites | data-loss | high | 3/3 |
| optional-get | optional-get-missing-fund | null-handling | medium | 3/3 |
| off-by-one | pagination-off-by-one | logic | medium | 3/3 |
| unsafe-map | price-cache-race | concurrency | high | 3/3 |
| hardcoded-key | pricing-key-in-code | security | high | 3/3 |
| key-in-logs | pricing-key-in-code | security | high | 3/3 |

## By category

| Category | `qwen3.8:27b` |
|---|---|
| performance | 100% (3/3) |
| logic | 100% (6/6) |
| security | 100% (12/12) |
| resource-leak | 100% (3/3) |
| async | 100% (3/3) |
| data-loss | 100% (3/3) |
| null-handling | 100% (3/3) |
| concurrency | 100% (3/3) |

## False alarms to check by hand

A false alarm only means the finding isn't in the answer key. Some may be real problems: if one is, add it to that case's case.json and it will count from then on.

**qwen3.8:27b**: 7 false alarms.

- boxed-long-compare (run 1): `src/main/java/com/acme/oms/compliance/QuantityLimitChecker.java:19` Equality vs. threshold check
- csv-reader-leak (run 1): `src/main/java/com/acme/oms/imports/TradeCsvImporter.java:24` Single malformed line aborts the entire import
- clean-notional-format (run 2): `web/src/format/notional.ts:12` No guard against non-finite values
- csv-reader-leak (run 2): `src/main/java/com/acme/oms/imports/TradeCsvImporter.java:23` Empty or malformed lines passed to Trade.fromCsv
- clean-notional-format (run 3): `web/src/format/notional.ts:9` Hardcoded 'en-US' locale
- csv-reader-leak (run 3): `src/main/java/com/acme/oms/imports/TradeCsvImporter.java:24` No guard for blank or whitespace-only lines
- pricing-key-in-code (run 3): `src/main/java/com/acme/oms/pricing/PricingClientConfig.java:19` No connect or read timeout configured

## How to read this

- **Caught** is recall: planted problems found, over all runs.
- **Precision** is the share of findings that hit a planted problem. Extra findings on a problem that's already caught are duplicates and don't count either way.
- **F1** balances the two: a model that flags everything, or one that flags nothing, scores low.
- **Lines on real diff lines** is the share of findings whose line number exists in the diff; the rest point at lines the model made up.
- Each review's raw answer and thinking are in answers/, so any score can be checked.
