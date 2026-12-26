## Docs sync for sample-repo-20261226-151725

**6 doc blocks are out of date: 6 fixed in docs-sync.patch.**

Compared where this branch left main with the files as they are now: 2 files changed. Checked 8 doc blocks with qwen3.5:9b in 507 s.

### Fixed (in docs-sync.patch)

#### InvoiceSender.send(String, boolean)

The method signature changed from send(String customerId) to send(String accountId, boolean dryRun). The documentation references 'customerId' which is wrong (should be 'accountId'), and it's missing documentation for the new 'dryRun' parameter.

- Found by the program: `@param customerId` names a parameter that send(String, boolean) doesn't have.
- Found by the program: Parameter `accountId` has no `@param` tag, though the others do.
- Found by the program: Parameter `dryRun` has no `@param` tag, though the others do.

```diff
-     * @param customerId the customer's id, for example "C-1042"
+     * @param accountId the account's id
+     * @param dryRun true if in dry run mode
```

#### README.md, "Usage" (lines 5-10)

The documentation references --max-retries which was removed and replaced with --retries in this change. The example command would fail because that flag no longer exists.

```diff
-java -jar invoice-sender.jar --customer C-1042 --max-retries 3
+java -jar invoice-sender.jar --customer C-1042 --retries 3
```

#### README.md, "Options" (lines 11-17)

The documentation mentions `--max-retries` which was renamed to `--retries`. It also doesn't document the new `--dry-run` flag or the `INVOICE_TIMEOUT_MS` environment variable setting.

```diff
-| `--max-retries N` | How many times to retry a failed send (default 3) |
+| `--retries N` | How many times to retry a failed send (default 3) |
+| `--dry-run` | Do not actually send, just print what would be sent
```

#### README.md, "Configuration" (lines 18-24)

The documentation references the removed environment variable `INVOICE_TIMEOUT_SECONDS` with a default of 30 seconds, but the code now uses `INVOICE_TIMEOUT_MS` with a default of 30000 milliseconds.

```diff
-| `INVOICE_TIMEOUT_SECONDS` | `30` | How long to wait for the mail server, in seconds |
+| `INVOICE_TIMEOUT_MS` | `30000` | How long to wait for the mail server, in milliseconds |
```

#### Javadoc in src/main/java/com/example/invoice/Main.java at line 3

The documentation mentions --max-retries (now --retries) and INVOICE_TIMEOUT_SECONDS (now INVOICE_TIMEOUT_MS), and is missing the new --dry-run flag.

```diff
- * The command line: {@code --customer ID [--max-retries N]}.
+ * The command line: {@code --customer ID [--retries N] [--dry-run]}.
- * Reads INVOICE_TIMEOUT_SECONDS and INVOICE_FROM from the environment.
+ * Reads INVOICE_TIMEOUT_MS and INVOICE_FROM from the environment.
```

Refused along the way: "Reads INVOICE_TIMEOUT_SECONDS and INVOICE_FROM from the e..." isn't in the block exactly as written.

#### README.md, "Using it from code" (lines 25-31)

The send method signature changed to require two arguments (String accountId, boolean dryRun), but the documentation example only passes one argument.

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

- InvoiceSender.DEFAULT_RETRIES: The documentation explains what DEFAULT_RETRIES represents conceptually without stating a specific value. Changing 3 to 5 doesn't make it wrong since no number is mentioned in the comment.
- InvoiceSender.sendAll(List<String>): The documentation describes the parameters and return value of sendAll. Although the internal call to send now passes an additional boolean argument, the public signature, parameter names, and description of sendAll remain unchanged.

