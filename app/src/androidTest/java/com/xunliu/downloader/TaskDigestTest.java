package com.xunliu.downloader;

import android.test.InstrumentationTestCase;

import java.io.File;
import java.io.FileOutputStream;
import java.util.UUID;

public class TaskDigestTest extends InstrumentationTestCase {

    private File testFile;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        File testDir = getInstrumentation().getTargetContext().getCacheDir();
        testFile = new File(testDir, "digest-test-" + UUID.randomUUID());
        try (FileOutputStream out = new FileOutputStream(testFile)) {
            out.write("hello".getBytes("UTF-8"));
        }
    }

    @Override
    protected void tearDown() throws Exception {
        testFile.delete();
        super.tearDown();
    }

    public void testMatchesKnownSha256AndRejectsMismatch() throws Exception {
        assertTrue(TaskDigest.matches(testFile,
                "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"));
        assertFalse(TaskDigest.matches(testFile, "00000000000000000000000000000000"));
    }

    public void testMissingAndEmptyFilesDoNotPass() throws Exception {
        assertFalse(TaskDigest.matches(new File(testFile.getPath() + ".missing"), ""));
        try (FileOutputStream out = new FileOutputStream(testFile)) {
            out.getFD().sync();
        }
        assertFalse(TaskDigest.matches(testFile, ""));
    }
}
