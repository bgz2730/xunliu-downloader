package com.xunliu.downloader;

import java.io.IOException;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.fail;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class DownloadResponseValidatorTest {

    @Test
    public void testFullResponseCanOnlyStartAtFileOffsetZero() throws Exception {
        DownloadResponseValidator.validate(200, 0, 1000, null);
        expectInvalid(200, 128, 1000, null);
    }

    @Test
    public void testPartialResponseRequiresMatchingContentRange() throws Exception {
        DownloadResponseValidator.validate(206, 100, 1000, "bytes 100-199/1000");
        expectInvalid(206, 100, 1000, "bytes 0-99/1000");
        expectInvalid(206, 100, 1000, "bytes 100-199/2000");
        expectInvalid(206, 100, 1000, null);
    }

    private void expectInvalid(int statusCode, long start, long size, String contentRange)
            throws Exception {
        try {
            DownloadResponseValidator.validate(statusCode, start, size, contentRange);
            fail("Expected response to be rejected");
        } catch (IOException expected) {
            // Expected: unsafe response metadata must not be written to the task file.
        }
    }
}
