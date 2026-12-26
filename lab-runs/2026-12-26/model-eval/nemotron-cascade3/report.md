# Model eval: PR reviews

Run on 2026-12-26 09:20 GMT-05:00. 13 test PRs (11 with 12 planted problems, 2 clean), 3 runs per PR. Thinking on, temperature 1, context 32768 tokens, line tolerance 3.

## Quality

Sorted by F1. Caught = a finding on the right file within 3 lines of the problem. Named = that finding also describes the problem.

| Model | Caught | Named it | High severity caught | Precision | F1 | False alarms | False alarms per clean PR | Unreadable or failed |
|---|---|---|---|---|---|---|---|---|
| `nemotron-cascade3` | 86% (31/36) | 86% (31/36) | 79% (19/24) | 76% | 0.81 | 10 | 0.83 | 2 of 39 |

## Speed

Review time leaves out loading the model, which happens once per model.

| Model | Load time | Median review | Slowest review | Output tokens per review | Writing speed | Lines on real diff lines |
|---|---|---|---|---|---|---|
| `nemotron-cascade3` | 0.0 s | 62.3 s | 250.7 s | 3551 | 46.8 tok/s | 97% (60/62) |

## Problem by problem

How many runs caught each planted problem.

| Problem | Test PR | Category | Severity | `nemotron-cascade3` |
|---|---|---|---|---|
| n-plus-one | allocation-n-plus-one | performance | medium | 3/3 |
| boxed-compare | boxed-long-compare | logic | high | 3/3 |
| missing-auth | cancel-endpoint-no-auth | security | high | 3/3 |
| reader-leak | csv-reader-leak | resource-leak | medium | 3/3 |
| foreach-async | foreach-async-cancel | async | high | 3/3 |
| query-injection | mongo-query-injection | security | high | 2/3 |
| save-overwrites | mongo-save-overwrites | data-loss | high | 2/3 |
| optional-get | optional-get-missing-fund | null-handling | medium | 3/3 |
| off-by-one | pagination-off-by-one | logic | medium | 3/3 |
| unsafe-map | price-cache-race | concurrency | high | 3/3 |
| hardcoded-key | pricing-key-in-code | security | high | 2/3 |
| key-in-logs | pricing-key-in-code | security | high | 1/3 |

## By category

| Category | `nemotron-cascade3` |
|---|---|
| performance | 100% (3/3) |
| logic | 100% (6/6) |
| security | 67% (8/12) |
| resource-leak | 100% (3/3) |
| async | 100% (3/3) |
| data-loss | 67% (2/3) |
| null-handling | 100% (3/3) |
| concurrency | 100% (3/3) |

## False alarms to check by hand

A false alarm only means the finding isn't in the answer key. Some may be real problems: if one is, add it to that case's case.json and it will count from then on.

**nemotron-cascade3**: 10 false alarms.

- clean-notional-format (run 1): `web/src/format/notional.ts:6` Missing null/undefined handling
- clean-notional-format (run 1): `web/src/format/notional.ts:9` Hardcoded locale and limited currency support
- pricing-key-in-code (run 1): `src/main/java/com/acme/oms/pricing/PricingClientConfig.java:23` Logging sensitive data
- pricing-key-in-code (run 1): `src/main/java/com/acme/oms/pricing/PricingClientConfig.java:8` Spring 6 dependency required
- clean-notional-format (run 2): `web/src/format/notional.ts:9` Hardcoded en-US locale in Intl.NumberFormat
- csv-reader-leak (run 2): `src/main/java/com/acme/oms/imports/TradeCsvImporter.java:24` Potential null entries in returned list
- pricing-key-in-code (run 2): `src/main/java/com/acme.oms.pricing.PricingClientConfig.java:15` Hardcoded pricing API key in source
- pricing-key-in-code (run 2): `src/main/java/com/acme.oms.pricing.PricingClientConfig.java:30` API key logged in plain text
- clean-extract-validation (run 3): `src/main/java/com/acme/oms/order/OrderBookingService.java:23` Missing null check for order quantity
- clean-notional-format (run 3): `web/src/format/notional.ts:1` Hardcoded currency list

## Failed reviews

- `nemotron-cascade3` on mongo-query-injection (run 2): the answer wasn't readable JSON
- `nemotron-cascade3` on mongo-save-overwrites (run 2): request timed out

## How to read this

- **Caught** is recall: planted problems found, over all runs.
- **Precision** is the share of findings that hit a planted problem. Extra findings on a problem that's already caught are duplicates and don't count either way.
- **F1** balances the two: a model that flags everything, or one that flags nothing, scores low.
- **Lines on real diff lines** is the share of findings whose line number exists in the diff; the rest point at lines the model made up.
- Each review's raw answer and thinking are in answers/, so any score can be checked.
