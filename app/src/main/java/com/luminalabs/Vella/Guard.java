package com.luminalabs.Vella;
import java.net.URI;

class Guard {
    static String redact(String s) {
        return s == null ? "" : s.replaceAll("[A-Za-z0-9_\\-\\.]{24,}", "[redacted]");
    }
    static String host(String url) {
        try {
            URI u = URI.create(url);
            return "https".equals(u.getScheme()) && u.getHost() != null ? u.getHost().toLowerCase() : "";
        } catch (IllegalArgumentException e) { return ""; }
    }
    static boolean within(String host, String domain) {
        return !domain.isEmpty() && (host.equals(domain) || host.endsWith("." + domain));
    }
    static boolean expired(long expires, long now) { return expires > 0 && now >= expires; }
}

