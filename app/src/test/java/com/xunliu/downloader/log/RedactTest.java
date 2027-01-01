package com.xunliu.downloader.log;

import org.json.JSONArray;
import org.json.JSONObject;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class RedactTest {

    @Test
    public void testRedactsSecretFieldsRecursivelyInsideArrays() throws Exception {
        JSONObject nested = new JSONObject();
        nested.put("access_token", "do-not-log-this");
        nested.put("message", "Bearer abcdef123456");

        JSONArray entries = new JSONArray();
        entries.put(nested);

        JSONObject input = new JSONObject();
        input.put("events", entries);
        JSONObject output = Redact.json(input);
        JSONObject event = output.getJSONArray("events").getJSONObject(0);

        assertEquals("<redacted>", event.getString("access_token"));
        assertEquals("Bearer ***", event.getString("message"));
    }
}
