## Docs sync for sample-repo-20261226-154947

**6 doc blocks are out of date: 1 fixed in docs-sync.patch, 5 for you to check by hand.**

Compared where this branch left main with the files as they are now: 2 files changed. Checked 8 doc blocks with lfm2.5:8b in 216 s.

### Check these by hand

- **InvoiceSender.send(String, boolean)**: The Javadoc still references a removed parameter 'customerId' and lacks documentation for the new boolean parameter; therefore it is out of date.
  - Found by the program: `@param customerId` names a parameter that send(String, boolean) doesn't have.
  - Found by the program: Parameter `accountId` has no `@param` tag, though the others do.
  - Found by the program: Parameter `dryRun` has no `@param` tag, though the others do.
  - Fix refused: "    /**\n * Sends the latest invoice to a customer.\n *\n..." isn't in the block exactly as written.
  - Fix refused: "    /**\n * Sends the latest invoice to a customer.\n *\n..." isn't in the block exactly as written.
- **README.md, "Options" (lines 11-17)**: The documentation references removed flag '--max-retries' and does not list added flags '--retries' and '--dry-run', making it inaccurate.
- **README.md, "Configuration" (lines 18-24)**: The documentation block still lists INVOICE_TIMEOUT_SECONDS which was removed, and does not include the newly added INVOICE_TIMEOUT_MS setting or the --dry-run flag.
  - Fix refused: "## Configuration\n\n| Variable | Default | What it does |..." isn't in the block exactly as written.
- **Javadoc in src/main/java/com/example/invoice/Main.java at line 3**: The Javadoc still references removed flag --max-retries and an incorrect setting INFO_TIMEOUT_SECONDS, making it outdated.
  - Fix refused: "/**\n * The command line: {@code --customer ID [--max-ret..." isn't in the block exactly as written.
  - Fix refused: "/**\n * The command line: {@code --customer ID [--max-ret..." isn't in the block exactly as written.
- **InvoiceSender.sendAll(List<String>)**: The documentation does not reflect the addition of the --dry-run flag, which changes the behavior of sendAll to optionally simulate sending.
  - Fix refused: "    /**\n     * Sends the latest invoice to every custome..." isn't in the block exactly as written.
  - Fix refused: "    /**\n     * Sends the latest invoice to every custome..." isn't in the block exactly as written.

### Fixed (in docs-sync.patch)

#### README.md, "Usage" (lines 5-10)

The usage line still references --max-retries, which was removed from Main.java and no longer exists.

```diff
-java -jar invoice-sender.jar --customer C-1042 --max-retries 3
+java -jar invoice-sender.jar --customer C-1042
```

Refused along the way: "## Usage\n\njava -jar invoice-sender.jar --customer C-104..." isn't in the block exactly as written.

### What the change did, as the program sees it

- Removed from all code: `--max-retries` (flag), `INVOICE_TIMEOUT_SECONDS` (setting)
- Added: `--retries` (flag), `--dry-run` (flag), `INVOICE_TIMEOUT_MS` (setting)
- Definition changed: `DEFAULT_RETRIES` in src/main/java/com/example/invoice/InvoiceSender.java
- Signature changed: `send(String)` → `send(String, boolean)` in src/main/java/com/example/invoice/InvoiceSender.java

### Checked and still right

- InvoiceSender.DEFAULT_RETRIES: The documentation block still correctly describes what DEFAULT_RETRIES means and does not mention a specific number, so no change is required.
- README.md, "Using it from code" (lines 25-31): The documentation block remains accurate; the README still correctly shows how to instantiate InvoiceSender and call send without additional flags or retry arguments, matching the current code after changes.

