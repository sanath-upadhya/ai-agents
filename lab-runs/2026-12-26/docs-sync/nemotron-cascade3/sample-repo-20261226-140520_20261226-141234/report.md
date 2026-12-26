## Docs sync for sample-repo-20261226-140520

**6 doc blocks are out of date: 6 fixed in docs-sync.patch.**

Compared where this branch left main with the files as they are now: 2 files changed. Checked 8 doc blocks with nemotron-cascade3 in 434 s.

### Fixed (in docs-sync.patch)

#### InvoiceSender.send(String, boolean)

The method signature changed to use parameters accountId and dryRun instead of customerId, but the Javadoc still references customerId as the parameter name and is missing a @param tag for the new dryRun parameter.

- Found by the program: `@param customerId` names a parameter that send(String, boolean) doesn't have.
- Found by the program: Parameter `accountId` has no `@param` tag, though the others do.
- Found by the program: Parameter `dryRun` has no `@param` tag, though the others do.

```diff
-     * @param customerId the customer's id, for example "C-1042"
+     * @param accountId the customer's id, for example "C-1042"
+     * @param dryRun if true, print the email content instead of sending it
```

#### README.md, "Usage" (lines 5-10)

The flag `--max-retries` in the usage example has been removed and replaced by `--retries` in the code change, so the example now uses a flag that no longer exists.

```diff
-java -jar invoice-sender.jar --customer C-1042 --max-retries 3
+java -jar invoice-sender.jar --customer C-1042 --retries 3
```

Refused along the way: "`--max-retries`" isn't in the block exactly as written.

#### README.md, "Options" (lines 11-17)

The documentation lists `--max-retries` which was renamed to `--retries` in the code change, and it does not mention the newly added `--dry-run` flag.

```diff
-| `--max-retries N` | How many times to retry a failed send (default 3) |
+| `--retries N` | How many times to retry a failed send (default 3) |
+| `--dry-run` | If true, prints the email body that would be sent and does not send. |
```

#### README.md, "Configuration" (lines 18-24)

The change replaced `INVOICE_TIMEOUT_SECONDS` with `INVOICE_TIMEOUT_MS` (and `--max-retries` with `--retries`), so the documentation still lists a variable that no longer exists and does not mention the new variable.

```diff
-| `INVOICE_TIMEOUT_SECONDS` | `30` | How long to wait for the mail server, in seconds |
+| `INVOICE_TIMEOUT_MS` | `30000` | How long to wait for the mail server, in milliseconds |
```

#### Javadoc in src/main/java/com/example/invoice/Main.java at line 3

The documentation still references --max-retries and INVOICE_TIMEOUT_SECONDS, both of which were removed in the code change. --max-retries was replaced by --retries, INVOICE_TIMEOUT_SECONDS was replaced by INVOICE_TIMEOUT_MS, and the timeout is now in milliseconds.

```diff
- * The command line: {@code --customer ID [--max-retries N]}.
+ * The command line: {@code --customer ID [--retries N]}.
- * Reads INVOICE_TIMEOUT_SECONDS and INVOICE_FROM from the environment.
+ * Reads INVOICE_TIMEOUT_MS and INVOICE_FROM from the environment.
```

#### README.md, "Using it from code" (lines 25-31)

The `send` method signature was changed to require a second boolean parameter (`dryRun`), so the call `sender.send("C-1042")` no longer matches the method definition.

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

- InvoiceSender.DEFAULT_RETRIES: The documentation block describes the function of `DEFAULT_RETRIES` (how many times a send is retried) without specifying the default value. Since the change only updates the default value from 3 to 5 and does not contradict the existing description, the block remains accurate.
- InvoiceSender.sendAll(List<String>): The documentation block describes the public behavior of sendAll, which remains unchanged: it still sends the latest invoice to every customer and returns the count of accepted invoices. The internal change to pass false to send is an implementation detail not covered by this Javadoc.

