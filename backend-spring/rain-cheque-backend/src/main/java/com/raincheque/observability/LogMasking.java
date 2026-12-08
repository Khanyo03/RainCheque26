package com.raincheque.observability;

/** Helpers for keeping personal data out of logs. */
public final class LogMasking {

    private LogMasking() {
    }

    /** Masks an email as {@code j***@d***.com}; returns {@code ***} for anything that is not an email. */
    public static String maskEmail(String email) {
        if (email == null || email.isBlank()) {
            return "***";
        }
        int at = email.indexOf('@');
        if (at <= 0 || at == email.length() - 1) {
            return "***";
        }
        String domain = email.substring(at + 1);
        int dot = domain.lastIndexOf('.');
        String tld = dot > 0 ? domain.substring(dot) : "";
        String domainHead = dot > 0 ? domain.substring(0, dot) : domain;
        return email.charAt(0) + "***@" + (domainHead.isEmpty() ? "" : domainHead.charAt(0)) + "***" + tld;
    }
}
