package com.microlift.mail;

import java.math.BigDecimal;

/** Text that the emails about money share. */
final class MailText {

    private static final int MAX_TITLE_LENGTH = 80;

    private MailText() {
    }

    /** For example ₹500 or ₹499.50. */
    static String amount(long minor, String currency) {
        String symbol = "INR".equalsIgnoreCase(currency) ? "₹" : currency + " ";
        return symbol + (minor % 100 == 0 ? String.valueOf(minor / 100) : BigDecimal.valueOf(minor, 2).toPlainString());
    }

    /**
     * A campaign title, which a user wrote: line breaks are removed so it cannot add mail
     * headers, and it is kept short.
     */
    static String title(String campaignTitle) {
        String title = oneLine(campaignTitle);
        if (title.isEmpty()) {
            return "a MicroLift campaign";
        }
        return title.length() <= MAX_TITLE_LENGTH ? title : title.substring(0, MAX_TITLE_LENGTH - 1) + "…";
    }

    /** Any text on one line: control characters, line breaks among them, become spaces. */
    static String oneLine(String text) {
        return text == null ? "" : text.replaceAll("[\\p{Cntrl}]+", " ").trim();
    }

    static String greeting(String fullName) {
        return "Hello " + (fullName == null || fullName.isBlank() ? "there" : oneLine(fullName)) + ",\n\n";
    }
}
