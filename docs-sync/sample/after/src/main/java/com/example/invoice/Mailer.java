package com.example.invoice;

/** Something that can deliver an email. The real one talks to a mail server. */
public interface Mailer {

    /**
     * Delivers one email.
     *
     * @param to   who it goes to
     * @param body the text
     * @return true if the mail server accepted it
     */
    boolean deliver(String to, String body);
}
