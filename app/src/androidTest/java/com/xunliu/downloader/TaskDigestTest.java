package com.xunliu.downloader;

import java.io.File;
import java.io.FileOutputStream;
import java.util.UUID;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class TaskDigestTest {

    private File testFile;

    @Before
    public void setUp() throws Exception {
        File testDir = InstrumentationRegistry.getInstrumentation()
                .getTargetContext().getCacheDir();
        testFile = new File(testDir, "digest-test-" + UUID.randomUUID());
        try (FileOutputStream out = new FileOutputStream(testFile)) {
            out.write("hello".getBytes("UTF-8"));
        }
    }

    @After
    public void tearDown() throws Exception {
        testFile.delete();
    }

    @Test
    public void testMatchesKnownSha256AndRejectsMismatch() throws Exception {
        assertTrue(TaskDigest.matches(testFile,
                "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"));
        assertFalse(TaskDigest.matches(testFile, "00000000000000000000000000000000"));
    }

    @Test
    public void testMissingAndEmptyFilesDoNotPass() throws Exception {
        assertFalse(TaskDigest.matches(new File(testFile.getPath() + ".missing"), ""));
        try (FileOutputStream out = new FileOutputStream(testFile)) {
            out.getFD().sync();
        }
        assertFalse(TaskDigest.matches(testFile, ""));
    }
}
