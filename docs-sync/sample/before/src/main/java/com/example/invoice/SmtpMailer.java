package com.example.invoice;

/** A stand-in for a real SMTP client, to keep the sample small. */
public class SmtpMailer implements Mailer {

    private final String from;
    private final int timeoutMillis;

    public SmtpMailer(String from, int timeoutMillis) {
        this.from = from;
        this.timeoutMillis = timeoutMillis;
    }

    @Override
    public boolean deliver(String to, String body) {
        System.out.println("From " + from + " to " + to + " (timeout " + timeoutMillis + " ms): " + body);
        return true;
    }
}
