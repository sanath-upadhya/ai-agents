## Docs sync for sample-repo-20261226-125452

**6 doc blocks are out of date: 6 fixed in docs-sync.patch.**

Compared where this branch left main with the files as they are now: 2 files changed. Checked 8 doc blocks with qwen3.8:27b in 167 s.

### Fixed (in docs-sync.patch)

#### InvoiceSender.send(String, boolean)

The @param tag still references the old parameter name `customerId` instead of `accountId`, and the new `boolean dryRun` parameter has no @param tag.

- Found by the program: `@param customerId` names a parameter that send(String, boolean) doesn't have.
- Found by the program: Parameter `accountId` has no `@param` tag, though the others do.
- Found by the program: Parameter `dryRun` has no `@param` tag, though the others do.

```diff
-     * @param customerId the customer's id, for example "C-1042"
+     * @param accountId the customer's id, for example "C-1042"
+     * @param dryRun if true, print the invoice body instead of sending it
```

#### README.md, "Usage" (lines 5-10)

The usage example uses `--max-retries`, which was renamed to `--retries` in the code change. The example will fail if a user copies it.

```diff
-java -jar invoice-sender.jar --customer C-1042 --max-retries 3
+java -jar invoice-sender.jar --customer C-1042 --retries 3
```

#### README.md, "Options" (lines 11-17)

The flag --max-retries was renamed to --retries, and a new --dry-run flag was added, but the options table still lists --max-retries and omits --dry-run.

```diff
-| `--max-retries N` | How many times to retry a failed send (default 3) |
+| `--retries N` | How many times to retry a failed send (default 3) |
+| `--dry-run` | Print what would be sent without actually sending |
```

#### README.md, "Configuration" (lines 18-24)

The setting was renamed from INVOICE_TIMEOUT_SECONDS to INVOICE_TIMEOUT_MS, the default changed from 30 to 30000, and the unit is now milliseconds rather than seconds.

```diff
-| `INVOICE_TIMEOUT_SECONDS` | `30` | How long to wait for the mail server, in seconds |
+| `INVOICE_TIMEOUT_MS` | `30000` | How long to wait for the mail server, in milliseconds |
```

#### Javadoc in src/main/java/com/example/invoice/Main.java at line 3

The Javadoc still references the removed flag `--max-retries` (renamed to `--retries`), the removed environment variable `INVOICE_TIMEOUT_SECONDS` (renamed to `INVOICE_TIMEOUT_MS`), and omits the newly added `--dry-run` flag.

```diff
- * The command line: {@code --customer ID [--max-retries N]}.
+ * The command line: {@code --customer ID [--retries N] [--dry-run]}.
- * Reads INVOICE_TIMEOUT_SECONDS and INVOICE_FROM from the environment.
+ * Reads INVOICE_TIMEOUT_MS and INVOICE_FROM from the environment.
```

#### README.md, "Using it from code" (lines 25-31)

The `send` method now takes a second `boolean dryRun` parameter (signature changed from `send(String)` to `send(String, boolean)`), so the code example that calls `sender.send("C-1042")` is missing that argument and will not compile.

```diff
-boolean sent = sender.send("C-1042");
+boolean sent = sender.send("C-1042", false);
```

### What the change did, as the program sees it

- Removed from all code: `--max-retries` (flag), `INVOICE_TIMEOUT_SECONDS` (setting)
- Added: `--retries` (flag), `--dry-run` (flag), `INVOICE_TIMEOUT_MS` (setting)
- Definition changed: `DEFAULT_RETRIES` in src/main/java/com/example/invoice/InvoiceSender.java
- Signature changed: `send(String)` → `send(String, boolean)` in src/main/java/com/example/invoice/InvoiceSender.java

### Checked and still right

- InvoiceSender.DEFAULT_RETRIES: The Javadoc comment describes what DEFAULT_RETRIES means conceptually ('How many times a failed send is retried, unless you say otherwise') without referencing a specific numeric value, so changing the value from 3 to 5 does not make the comment false.
- InvoiceSender.sendAll(List<String>): The change is purely internal: send(id) became send(id, false), which just passes a new 'dry-run' flag (false = actually send). The external contract of sendAll—sends the latest invoice to every customer and returns how many were accepted—remains exactly as described in the Javadoc.

