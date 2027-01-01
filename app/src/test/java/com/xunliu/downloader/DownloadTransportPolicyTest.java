package com.xunliu.downloader;

import java.net.URL;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class DownloadTransportPolicyTest {

    @Test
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

    @Test
    public void testConfiguredMirrorRejectsPublicHttpAndCredentials() throws Exception {
        assertFalse(DownloadTransportPolicy.isConfiguredMirrorAllowed(
                "http://mirror.example.com/gh/"));
        assertFalse(DownloadTransportPolicy.isConfiguredMirrorAllowed(
                "https://user:password@mirror.example.com/gh/"));
    }

    @Test
    public void testAuthenticatedFinalUrlRequiresHttps() throws Exception {
        assertTrue(DownloadTransportPolicy.isSafeFinalUrl(
                new URL("https://github.com/repo/archive.zip"), true));
        assertFalse(DownloadTransportPolicy.isSafeFinalUrl(
                new URL("http://127.0.0.1:8080/archive.zip"), true));
        assertFalse(DownloadTransportPolicy.isSafeFinalUrl(
                new URL("http://mirror.example.com/archive.zip"), false));
    }

    @Test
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
