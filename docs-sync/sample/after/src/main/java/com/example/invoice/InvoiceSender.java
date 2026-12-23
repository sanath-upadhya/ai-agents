package com.example.invoice;

import java.util.List;

/**
 * Sends one invoice email per customer, retrying when the mail server fails.
 */
public class InvoiceSender {

    /** How many times a failed send is retried, unless you say otherwise. */
    public static final int DEFAULT_RETRIES = 5;

    private final Mailer mailer;
    private final int retries;

    public InvoiceSender(Mailer mailer) {
        this(mailer, DEFAULT_RETRIES);
    }

    public InvoiceSender(Mailer mailer, int retries) {
        this.mailer = mailer;
        this.retries = retries;
    }

    /**
     * Sends the latest invoice to a customer.
     *
     * @param customerId the customer's id, for example "C-1042"
     * @return true if the mail server accepted the email
     */
    public boolean send(String accountId, boolean dryRun) {
        String body = "Your latest invoice, " + accountId;
        if (dryRun) {
            System.out.println("Would send: " + body);
            return true;
        }
        for (int attempt = 0; attempt <= retries; attempt++) {
            if (mailer.deliver(accountId, body)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Sends the latest invoice to every customer in the list.
     *
     * @param customerIds the customers
     * @return how many invoices the mail server accepted
     */
    public int sendAll(List<String> customerIds) {
        int sent = 0;
        for (String id : customerIds) {
            if (send(id, false)) {
                sent++;
            }
        }
        return sent;
    }
}
