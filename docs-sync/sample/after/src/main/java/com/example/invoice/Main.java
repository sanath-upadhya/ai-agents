package com.example.invoice;

/**
 * The command line: {@code --customer ID [--max-retries N]}.
 *
 * Reads INVOICE_TIMEOUT_SECONDS and INVOICE_FROM from the environment.
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        String customer = null;
        int retries = InvoiceSender.DEFAULT_RETRIES;
        boolean dryRun = false;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--customer" -> customer = args[++i];
                case "--retries" -> retries = Integer.parseInt(args[++i]);
                case "--dry-run" -> dryRun = true;
                default -> throw new IllegalArgumentException("Unknown option " + args[i]);
            }
        }
        int timeoutMillis = Integer.parseInt(System.getenv().getOrDefault("INVOICE_TIMEOUT_MS", "30000"));
        String from = System.getenv().getOrDefault("INVOICE_FROM", "billing@example.com");
        Mailer mailer = new SmtpMailer(from, timeoutMillis);
        boolean sent = new InvoiceSender(mailer, retries).send(customer, dryRun);
        System.out.println(sent ? "Sent." : "Couldn't send.");
    }
}
