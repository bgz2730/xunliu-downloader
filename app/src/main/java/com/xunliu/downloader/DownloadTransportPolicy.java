package com.xunliu.downloader;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/** Central URL policy for download and redirect transports. */
final class DownloadTransportPolicy {

    private DownloadTransportPolicy() {
    }

    static final class MirrorValidation {
        final String saved;
        final int rejectedPublicHttp;
        final int rejectedCredential;
        final int rejectedInvalid;

        MirrorValidation(String saved, int rejectedPublicHttp,
                         int rejectedCredential, int rejectedInvalid) {
            this.saved = saved;
            this.rejectedPublicHttp = rejectedPublicHttp;
            this.rejectedCredential = rejectedCredential;
            this.rejectedInvalid = rejectedInvalid;
        }

        int rejectedCount() {
            return rejectedPublicHttp + rejectedCredential + rejectedInvalid;
        }
    }

    static MirrorValidation validateCustomMirrors(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return new MirrorValidation("", 0, 0, 0);
        }
        List<String> kept = new ArrayList<>();
        int publicHttp = 0;
        int credential = 0;
        int invalid = 0;
        for (String part : raw.split("[\\n,;\\s]+")) {
            String value = part == null ? "" : part.trim();
            if (value.isEmpty()) continue;
            try {
                String candidate = value.contains("{url}")
                        ? value.replace("{url}", "https://example.invalid/")
                        : value;
                URI uri = new URI(candidate);
                if (uri.getRawUserInfo() != null) {
                    credential++;
                    continue;
                }
                if ("http".equalsIgnoreCase(uri.getScheme())
                        && !isLoopbackHost(uri.getHost())) {
                    publicHttp++;
                    continue;
                }
            } catch (URISyntaxException ignored) {
                invalid++;
                continue;
            }
            if (!isConfiguredMirrorAllowed(value)) {
                invalid++;
                continue;
            }
            if (!value.contains("{url}") && !value.endsWith("/")) value += "/";
            if (!kept.contains(value)) kept.add(value);
        }
        StringBuilder saved = new StringBuilder();
        for (String value : kept) {
            if (saved.length() > 0) saved.append('\n');
            saved.append(value);
        }
        return new MirrorValidation(saved.toString(), publicHttp, credential, invalid);
    }

    static boolean isLoopbackHost(String host) {
        if (host == null) return false;
        String value = host.trim().toLowerCase(java.util.Locale.US);
        if (value.startsWith("[") && value.endsWith("]")) {
            value = value.substring(1, value.length() - 1);
        }
        return "localhost".equals(value)
                || "127.0.0.1".equals(value)
                || "::1".equals(value);
    }

    static boolean isConfiguredMirrorAllowed(String url) {
        if (url == null) return false;
        try {
            String candidate = url.trim();
            if (candidate.contains("{url}")) {
                candidate = candidate.replace("{url}", "https://example.invalid/");
            }
            URI uri = new URI(candidate);
            String scheme = uri.getScheme();
            if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) {
                return false;
            }
            if (uri.getRawUserInfo() != null) return false;
            if ("http".equalsIgnoreCase(scheme)) return isLoopbackHost(uri.getHost());
            return true;
        } catch (URISyntaxException e) {
            return false;
        }
    }

    static boolean isSafeFinalUrl(URL url, boolean requireHttps) {
        if (url == null) return false;
        String scheme = url.getProtocol();
        if ("https".equalsIgnoreCase(scheme)) return true;
        if (!"http".equalsIgnoreCase(scheme)) return false;
        if (requireHttps) return false;
        return isLoopbackHost(url.getHost());
    }
}
