package com.xunliu.downloader;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

/**
 * 天气问候（2.30.58）：按当前温度与天气，让内置 AI 写一句暖心的话放在副信息第一行。
 *
 * <p>为什么要缓存：这句话一小时才该变一次。每次回前台都打一次模型，既费额度又让
 * 首页多一次等待。这里按「温度 + 天气码 + 当前小时」做 key，同一小时内直接给上次那句。
 *
 * <p>AI 挂掉（中继不通、额度用尽）就退回 {@link Sky#tip(Context)} 的本地规则，
 * 那一行永远不会是空的。
 */
public final class SkyAi {

    private static final String PREF = "sky_ai";

    private SkyAi() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /**
     * 取一句话。命中缓存就立刻回调；没有就后台让 AI 写，写完回调。
     * 回调一定在主线程。
     */
    public static void greet(final Context ctx, final int temp, final int code,
                             final String city, final Callback cb) {
        final Context app = ctx.getApplicationContext();
        final String key = temp + "|" + code + "|" + hour();
        String cached = sp(app).getString("k", "");
        if (key.equals(cached)) {
            String v = sp(app).getString("v", "");
            if (!TextUtils.isEmpty(v)) {
                main(cb, v);
                return;
            }
        }
        final String prompt = buildPrompt(temp, code, city);
        AiClient.chat(app, prompt, null, null, new AiClient.Callback() {
            @Override
            public void onOk(String reply) {
                String one = clean(reply);
                if (TextUtils.isEmpty(one)) {
                    main(cb, Sky.tip(app));
                    return;
                }
                sp(app).edit().putString("k", key).putString("v", one).apply();
                main(cb, one);
            }

            @Override
            public void onErr(String message) {
                main(cb, Sky.tip(app));
            }
        });
    }

    private static int hour() {
        java.util.Calendar c = java.util.Calendar.getInstance();
        return c.get(java.util.Calendar.YEAR) * 10000
                + (c.get(java.util.Calendar.MONTH) + 1) * 100
                + c.get(java.util.Calendar.DAY_OF_MONTH) * 24
                + c.get(java.util.Calendar.HOUR_OF_DAY);
    }

    private static String buildPrompt(int temp, int code, String city) {
        StringBuilder sb = new StringBuilder();
        sb.append("现在").append(city == null || city.isEmpty() ? "" : city + "的")
                .append("气温 ").append(temp).append("°C，天气「").append(Sky.word(code)).append("」。");
        sb.append("请写一句 18~28 字的暖心问候，给手机下载商店的用户看，放在首页标题下面。");
        sb.append("要求：只用一句，不要引号、不要emoji、不要「你好」「亲爱的」这类开场；");
        sb.append("要落到具体动作（穿什么、带不带伞、喝不喝水、走哪边），让人一眼知道该干嘛；");
        sb.append("语气自然口语，像朋友提醒，别写「请注意保暖」这种空话。只输出这一句。");
        return sb.toString();
    }

    /** 去掉模型爱加的引号、前缀和换行，只留一句。 */
    private static String clean(String text) {
        if (text == null) return "";
        String s = text.trim();
        s = s.replace("```", "").trim();
        int nl = s.indexOf('\n');
        if (nl > 0) s = s.substring(0, nl).trim();
        while (s.length() > 1 && (s.charAt(0) == '「' || s.charAt(0) == '“' || s.charAt(0) == '"'
                || s.charAt(0) == '\'')) {
            s = s.substring(1).trim();
        }
        while (s.length() > 1 && (s.endsWith("」") || s.endsWith("”") || s.endsWith("\"")
                || s.endsWith("'")) ) {
            s = s.substring(0, s.length() - 1).trim();
        }
        if (s.startsWith("问候：") || s.startsWith("答案：")) s = s.substring(3).trim();
        if (s.length() > 40) s = s.substring(0, 40);
        return s;
    }

    private static void main(final Callback cb, final String text) {
        if (cb == null) return;
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                cb.onText(text);
            }
        });
    }

    public interface Callback {
        void onText(String text);
    }
}
