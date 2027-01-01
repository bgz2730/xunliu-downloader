package com.xunliu.downloader;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/** Stream-based SHA-256 verification for completed task files. */
final class TaskDigest {

    private TaskDigest() {
    }

    static boolean matches(File file, String expected)
            throws IOException, NoSuchAlgorithmException {
        if (file == null || !file.exists() || file.length() <= 0) return false;
        if (expected == null || expected.isEmpty()) return true;

        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[128 * 1024];
            int count;
            while ((count = in.read(buffer)) > 0) digest.update(buffer, 0, count);
        }

        StringBuilder actual = new StringBuilder(64);
        for (byte value : digest.digest()) {
            actual.append(String.format(Locale.US, "%02x", value));
        }
        return actual.toString().equalsIgnoreCase(expected);
    }
}
