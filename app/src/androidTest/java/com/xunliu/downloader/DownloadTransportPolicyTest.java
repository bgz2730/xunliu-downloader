package com.xunliu.downloader;

import android.test.InstrumentationTestCase;

import java.net.URL;

public class DownloadTransportPolicyTest extends InstrumentationTestCase {

    public void testConfiguredMirrorAllowsHttpsAndLoopbackHttp() throws Exception {
        assertTrue(DownloadTransportPolicy.isConfiguredMirrorAllowed(
                "https://mirror.example.com/gh/"));
        assertTrue(DownloadTransportPolicy.isConfiguredMirrorAllowed(
                "http://127.0.0.1:8080/gh/"));
        assertTrue(DownloadTransportPolicy.isConfiguredMirrorAllowed(
                "http://localhost:8080/gh/"));
        assertTrue(DownloadTransportPolicy.isConfiguredMirrorAllowed(
                "https://mirror.example.com/download?url={url}"));
    }

    public void testConfiguredMirrorRejectsPublicHttpAndCredentials() throws Exception {
        assertFalse(DownloadTransportPolicy.isConfiguredMirrorAllowed(
                "http://mirror.example.com/gh/"));
        assertFalse(DownloadTransportPolicy.isConfiguredMirrorAllowed(
                "https://user:password@mirror.example.com/gh/"));
    }

    public void testAuthenticatedFinalUrlRequiresHttps() throws Exception {
        assertTrue(DownloadTransportPolicy.isSafeFinalUrl(
                new URL("https://github.com/repo/archive.zip"), true));
        assertFalse(DownloadTransportPolicy.isSafeFinalUrl(
                new URL("http://127.0.0.1:8080/archive.zip"), true));
        assertFalse(DownloadTransportPolicy.isSafeFinalUrl(
                new URL("http://mirror.example.com/archive.zip"), false));
    }

    public void testSettingsValidationFiltersUnsafeEntriesAndKeepsLoopback() throws Exception {
        DownloadTransportPolicy.MirrorValidation result =
                DownloadTransportPolicy.validateCustomMirrors(
                        "https://mirror.example.com/gh/\n"
                                + "http://mirror.example.com/gh/\n"
                                + "http://127.0.0.1:8080/gh/\n"
                                + "https://user:password@mirror.example.com/gh/");
        assertEquals(1, result.rejectedPublicHttp);
        assertEquals(1, result.rejectedCredential);
        assertEquals(2,
                result.saved.split("\\n").length);
        assertTrue(result.saved.contains("https://mirror.example.com/gh/"));
        assertTrue(result.saved.contains("http://127.0.0.1:8080/gh/"));
    }
}
