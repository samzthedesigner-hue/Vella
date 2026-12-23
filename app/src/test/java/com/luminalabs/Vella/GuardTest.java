package com.luminalabs.Vella;
import org.junit.Test;
import static org.junit.Assert.*;

public class GuardTest {
    @Test public void redactsKeys() {
        assertFalse(Guard.redact("key sk_test_abcdefghijklmnopqrstuvwxyz").contains("abcdef"));
    }
    @Test public void onlyHttps() {
        assertEquals("", Guard.host("http://github.com"));
        assertEquals("api.github.com", Guard.host("https://api.github.com/user"));
    }
    @Test public void lookalikeDomainsRejected() {
        assertTrue(Guard.within("api.github.com", "github.com"));
        assertFalse(Guard.within("evilgithub.com", "github.com"));
        assertFalse(Guard.within(Guard.host("https://github.com@evil.com/"), "github.com"));
    }
    @Test public void expiry() {
        assertTrue(Guard.expired(5, 10));
        assertFalse(Guard.expired(0, 10));
    }
}

