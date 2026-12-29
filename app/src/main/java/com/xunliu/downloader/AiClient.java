package com.xunliu.downloader;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * 主页悬浮 AI 的客户端（2.30.27）。
 *
 * <p>只走 **OpenAI 兼容** 的 {@code POST /chat/completions}：国内大部分「私人服务商」都是这套
 * （one-api / new-api / 自建中转、DeepSeek、Moonshot、通义、智谱的兼容端点都吃）。
 * 所以设置里只有三格：接口地址（含 /v1）、Key、模型名。换服务商只改这三格，代码不用动。
 *
 * <p>**不做流式**。流式要处理 SSE 分帧、增量渲染、断线重连，这套 UI 用不上；非流式一次回包
 * 最稳，失败也好回话。请求一律在后台线程，回调切回主线程。
 */
public final class AiClient {

    /** 内置接口（用户的服务商，OpenAI 兼容 /chat/completions）。设置里可覆盖。 */
    public static final String DEFAULT_BASE = "https://api.h7eec5fb6.nyat.app:57066/v1";

    /** 内置模型。 */
    public static final String DEFAULT_MODEL = "deepseek-daypass";

    /**
     * 内置 Key：XOR + Base64 混淆，运行时还原（见 AiVault.deob）。
     *
     * <p>为什么要混淆：这个 key 必须随 APK 走，明文放常量 {@code strings libapp.so} 就抄走了。
     * 这不是加密（对称混淆谁都解得开），只是别让人顺手一搜就拿到。真正保护的走
     * {@link AiVault}（AndroidKeyStore AES/GCM）—— 用户自己在设置里填的那把是加密存的。
     */
    private static final String BUILTIN_KEY_OBF = "RFwaT05CGlMOVA4FBw9WBAMFBlUAAQcFBlUPBwAAAVEDUlEBDg9UDgBTU1ZTB1U=";

    private AiClient() {
    }

    /** 让模型把一句话提炼成搜索关键词（搜不到时用它换词重搜）。 */
    public static void keywords(final Context ctx, final String q, final Callback cb) {
        chat(ctx, "把下面这句话提炼成仓库搜索关键词。只输出关键词本身（1-3 个英文单词，或者一个项目名），"
                + "不要引号、不要解释、不要句子、不要编号。\n原句：" + q, null, null, null, cb);
    }

    /**
     * 2.30.31：接口地址 / Key / 模型名一律走内置，**不再读设置**。
     *
     * <p>为什么改：用户要求把设置里那组「接口地址 / API Key / 模型名」删掉 ——
     * 一是把私人服务商域名和填过的 key 摆在设置页本身就是暴露面，二是这组对普通使用没意义。
     * 设置页已经连整组一起移除，这里同步锁死到内置值，避免老版本残留的 prefs 值继续生效。
     */
    public static String base(Context c) {
        return DEFAULT_BASE;
    }

    public static String key(Context c) {
        return AiVault.deob(BUILTIN_KEY_OBF);
    }

    public static String model(Context c) {
        return DEFAULT_MODEL;
    }

    public interface Callback {
        void onOk(String reply);

        void onErr(String message);
    }

    /**
     * 一条用户消息发出去，等一整段回复。
     *
     * @param attach 附件正文（已由调用方截断），null/空 = 纯文字
     * @param attachName 附件名（只用于给模型交代来源）
     */
    public static void chat(final Context ctx, final String prompt, final String attach,
                            final String attachName, final Callback cb) {
        chat(ctx, prompt, attach, attachName, null, cb);
    }

    /**
     * 带图片的一轮对话（2.30.30）。
     *
     * @param imageB64 图片的 base64（已缩放 + JPEG 压缩），null = 纯文本；
     *                 走 OpenAI vision 的 content 数组格式，服务商不支持就直接回错误原文
     */
    public static void chat(final Context ctx, final String prompt, final String attach,
                            final String attachName, final String imageB64, final Callback cb) {
        chat(ctx, prompt, attach, attachName, imageB64, null, cb);
    }

    /**
     * 带历史上下文的一轮对话（2.30.31）。
     *
     * @param history 最近几轮压成的 "用户：… 助手：…"，null = 不带上文；
     *                拼在 system 里而不是塞 messages，最简单也最不容易被服务商挑剔
     */
    public static void chat(final Context ctx, final String prompt, final String attach,
                            final String attachName, final String imageB64, final String history,
                            final Callback cb) {
        final Context app = ctx.getApplicationContext();
        final Handler ui = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override
            public void run() {
                String reply = null;
                String err = null;
                HttpURLConnection c = null;
                try {
                    String base = base(app);
                    if (!base.endsWith("/")) base = base + "/";
                    URL url = new URL(base + "chat/completions");
                    c = (HttpURLConnection) url.openConnection(java.net.Proxy.NO_PROXY);
                    c.setRequestMethod("POST");
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(90000);
                    c.setDoOutput(true);
                    c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    c.setRequestProperty("Authorization", "Bearer " + key(app));

                    JSONObject body = new JSONObject();
                    body.put("model", model(app));
                    JSONArray msgs = new JSONArray();
                    JSONObject m0 = new JSONObject();
                    m0.put("role", "system");
                    String sys = "你是这个应用内置的助手，回答要短、直接、说人话，不要客套。"
                            + "附件里是用户给你的文件内容，按需引用。"
                            + "\n你能让 App 做一件事：当用户明确要打开某个页面时，在回答最后单独一行写"
                            + "[[ACT:open|settings]]（可选 store/follow/msg/gh/download/settings），"
                            + "其余情况绝对不要写这个标记。";
                    if (history != null && !history.trim().isEmpty()) {
                        sys = sys + "\n\n最近几轮对话（保持上下文用，不要复述、不要总结）：\n" + history.trim();
                    }
                    m0.put("content", sys);
                    msgs.put(m0);
                    JSONObject m1 = new JSONObject();
                    m1.put("role", "user");
                    String userText = prompt;
                    if (attach != null && !attach.trim().isEmpty()) {
                        String nm = (attachName == null || attachName.isEmpty()) ? "附件" : attachName;
                        userText = "【附件：" + nm + "】\n" + attach.trim()
                                + "\n\n我的问题：" + (prompt == null || prompt.trim().isEmpty() ? "看看这个附件，说说要点。" : prompt);
                    }
                    if (imageB64 != null && !imageB64.isEmpty()) {
                        JSONArray parts = new JSONArray();
                        JSONObject pt = new JSONObject();
                        pt.put("type", "text");
                        pt.put("text", userText);
                        parts.put(pt);
                        JSONObject pi = new JSONObject();
                        pi.put("type", "image_url");
                        JSONObject iu = new JSONObject();
                        // data URL 直塞，不上传任何第三方图床
                        iu.put("url", "data:image/jpeg;base64," + imageB64);
                        pi.put("image_url", iu);
                        parts.put(pi);
                        m1.put("content", parts);
                    } else {
                        m1.put("content", userText);
                    }
                    msgs.put(m1);
                    body.put("messages", msgs);
                    body.put("temperature", 0.6);
                    body.put("max_tokens", 1200);

                    byte[] out = body.toString().getBytes(StandardCharsets.UTF_8);
                    OutputStream os = c.getOutputStream();
                    os.write(out);
                    os.flush();
                    os.close();

                    int code = c.getResponseCode();
                    InputStream is = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream();
                    StringBuilder sb = new StringBuilder();
                    if (is != null) {
                        BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                        br.close();
                    }
                    String raw = sb.toString();
                    if (code >= 200 && code < 300) {
                        JSONObject o = new JSONObject(raw);
                        JSONArray ch = o.optJSONArray("choices");
                        if (ch != null && ch.length() > 0) {
                            JSONObject c0 = ch.optJSONObject(0);
                            JSONObject msg = c0 == null ? null : c0.optJSONObject("message");
                            reply = msg == null ? null : msg.optString("content", null);
                        }
                        if (reply == null || reply.trim().isEmpty()) {
                            err = "服务商回了空内容（模型名或 Key 可能不对）";
                        }
                    } else {
                        String d = raw;
                        try {
                            JSONObject o = new JSONObject(raw);
                            JSONObject e = o.optJSONObject("error");
                            if (e != null && e.optString("message", "").length() > 0) d = e.optString("message");
                        } catch (Throwable ignored) {
                        }
                        if (d.length() > 220) d = d.substring(0, 220) + "…";
                        err = "HTTP " + code + (d.isEmpty() ? "" : " · " + d);
                    }
                } catch (Throwable e) {
                    String m = String.valueOf(e.getMessage());
                    if (m == null || m.equals("null") || m.trim().isEmpty()) m = e.getClass().getSimpleName();
                    err = m;
                } finally {
                    if (c != null) c.disconnect();
                }
                final String fReply = reply;
                final String fErr = err;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (fErr != null) cb.onErr(fErr);
                        else cb.onOk(fReply);
                    }
                });
            }
        }, "ai-chat").start();
    }
}
