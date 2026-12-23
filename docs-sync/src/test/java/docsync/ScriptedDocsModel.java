package docsync;

import docsync.llm.ChatModel;
import docsync.llm.ModelReply;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * A pretend model for the tests. It reads which doc block it's being asked about from the
 * prompt and gives a canned answer, so the whole program around it (finding the blocks, the
 * checks, the retries, the patch, --apply) runs for real.
 */
final class ScriptedDocsModel implements ChatModel {

    final List<String> prompts = new ArrayList<>();
    private final Function<String, String> answer;

    ScriptedDocsModel(Function<String, String> answer) {
        this.answer = answer;
    }

    @Override
    public ModelReply ask(String system, String user) throws IOException {
        prompts.add(user);
        String reply = answer.apply(user);
        if (reply == null) {
            throw new IOException("the script has no answer for this prompt");
        }
        return new ModelReply(reply, "Thinking about: " + blockName(user));
    }

    @Override
    public String name() {
        return "scripted-model";
    }

    static String blockName(String prompt) {
        int at = prompt.indexOf("## The documentation block (");
        if (at < 0) {
            return "";
        }
        int end = prompt.indexOf('\n', at);
        return prompt.substring(at + "## The documentation block (".length(), end - 1);
    }

    /** The answers for the sample repo: what a good model run should look like. */
    static String sampleAnswer(String prompt) {
        String block = blockName(prompt);
        if (block.equals("InvoiceSender.send(String, boolean)")) {
            return json(true, "The parameter was renamed to accountId and dryRun was added.",
                    " * @param customerId the customer's id, for example \\\"C-1042\\\"",
                    " * @param accountId the account's id, for example \\\"C-1042\\\"\\n * @param dryRun if true, print the invoice instead of sending it");
        }
        if (block.startsWith("Javadoc in src/main/java/com/example/invoice/Main.java")) {
            return """
                    {"stale": true, "reason": "--max-retries became --retries, --dry-run was added, and the timeout is now INVOICE_TIMEOUT_MS.",
                     "edits": [{"find": "{@code --customer ID [--max-retries N]}", "replace": "{@code --customer ID [--retries N] [--dry-run]}"},
                               {"find": "INVOICE_TIMEOUT_SECONDS", "replace": "INVOICE_TIMEOUT_MS"}]}
                    """;
        }
        if (block.startsWith("README.md, \"Usage\"")) {
            return json(true, "The flag is now --retries.", "--max-retries 3", "--retries 3");
        }
        if (block.startsWith("README.md, \"Options\"")) {
            if (!prompt.contains("The program refused some of your edits")) {
                // First try: the text to find isn't copied exactly, so the program refuses it.
                return json(true, "Renamed flag.", "| `--max-retries` | retries |", "| `--retries` | retries |");
            }
            return json(true, "--max-retries became --retries (default now 5), and --dry-run is new.",
                    "| `--max-retries N` | How many times to retry a failed send (default 3) |",
                    "| `--retries N` | How many times to retry a failed send (default 5) |\\n| `--dry-run` | Print the invoices instead of sending them |");
        }
        if (block.startsWith("README.md, \"Configuration\"")) {
            if (!prompt.contains("wasn't a JSON object")) {
                return "Let me think. The timeout setting was renamed, so this table is wrong.";
            }
            return json(true, "The timeout setting is now INVOICE_TIMEOUT_MS, in milliseconds, default 30000.",
                    "| `INVOICE_TIMEOUT_SECONDS` | `30` | How long to wait for the mail server, in seconds |",
                    "| `INVOICE_TIMEOUT_MS` | `30000` | How long to wait for the mail server, in milliseconds |");
        }
        if (block.startsWith("README.md, \"Using it from code\"")) {
            return json(true, "send now takes a dryRun flag.", "sender.send(\\\"C-1042\\\");", "sender.send(\\\"C-1042\\\", false);");
        }
        if (block.equals("InvoiceSender.DEFAULT_RETRIES")) {
            return "{\"stale\": false, \"reason\": \"It gives no number, so it's still right.\", \"edits\": []}";
        }
        if (block.equals("InvoiceSender.sendAll(List<String>)")) {
            return "{\"stale\": false, \"reason\": \"It still sends to every customer and returns the count.\", \"edits\": []}";
        }
        return null;
    }

    private static String json(boolean stale, String reason, String find, String replace) {
        return "{\"stale\": " + stale + ", \"reason\": \"" + reason + "\", \"edits\": [{\"find\": \"" + find
                + "\", \"replace\": \"" + replace + "\"}]}";
    }
}
