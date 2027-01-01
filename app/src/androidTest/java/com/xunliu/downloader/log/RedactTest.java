package com.xunliu.downloader.log;

import org.json.JSONArray;
import org.json.JSONObject;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;

@RunWith(AndroidJUnit4.class)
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
