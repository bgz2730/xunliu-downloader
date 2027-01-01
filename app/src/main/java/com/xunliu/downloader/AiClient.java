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
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 主页悬浮 AI 的客户端（2.30.27；2.30.35 自动档；2.30.36 「先想再答」全局化）。
 *
 * <p>只走 **OpenAI 兼容** 的 {@code POST /chat/completions}。
 *
 * <p>2.30.37：站外搜索整层移除，所有消息只走官方思考通道。
 * 2.30.38：档位锁高档。2.30.41：**档位不再发**——实测传了反而压住思考深度，
 * 不传才是模型满深度；上游吐 {@code reasoning_content} 就展示。
 *
 * <p>请求一律在后台线程，回调切回主线程。
 */
public final class AiClient {

    /** 内置接口（用户的服务商，OpenAI 兼容 /chat/completions）。2.30.161 起换成 mz.rqez.cn。 */
    public static final String DEFAULT_BASE = "https://mz.rqez.cn/v1";

    /** 内置模型（2.30.161 换成服务商给的模型名，不再带 -1214 尾巴）。 */
    public static final String DEFAULT_MODEL = "deepseek-v4.1-flash";

    /** 上一次请求实际落到哪个模型（响应体里的 model 字段，可能和请求名不一样）。 */
    public static volatile String LAST_MODEL = "";

    /** 思考档位（2.30.35）。数值只用于本地排序，发给服务商时换成 low/medium/high。 */
    public static final int EFFORT_LOW = 0;
    public static final int EFFORT_MID = 1;
    public static final int EFFORT_HIGH = 2;

    /**
     * 内置 Key：XOR + Base64 混淆，运行时还原（见 AiVault.deob）。
     */
    private static final String BUILTIN_KEY_OBF = "RFwaVlRDGmUDX3x7ZlMAUXFcAFBjW2NifQV4flBtfQBRZVAEegZgQQZSbnxkQmZAflg=";

    private AiClient() {
    }
    /** function calling 的工具清单（2.30.42）。模型自己决定何时调、调哪个。 */
    private static final String TOOLS_JSON = "["
            + "{\"type\":\"function\",\"function\":{\"name\":\"web_search\","
            + "\"description\":\"联网搜索网页。实时信息（今天的天气、新闻、票价、场次、官网公告、版本发布）先用它搜。\","
            + "\"parameters\":{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\",\"description\":\"搜索词，中文即可\"}},\"required\":[\"query\"]}}},"
            + "{\"type\":\"function\",\"function\":{\"name\":\"web_fetch\","
            + "\"description\":\"抓取一个网页的正文（去标签后的纯文字）。搜索给了链接但摘要不够时用它读原文。\","
            + "\"parameters\":{\"type\":\"object\",\"properties\":{\"url\":{\"type\":\"string\",\"description\":\"http 或 https 链接\"}},\"required\":[\"url\"]}}},"
            + "{\"type\":\"function\",\"function\":{\"name\":\"search_repo\","
            + "\"description\":\"在这个 App 的站内搜 GitHub 仓库（软件、模块、插件、apk）。用户要找能下装的东西时用它。\","
            + "\"parameters\":{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\"}},\"required\":[\"query\"]}}},"
            + "{\"type\":\"function\",\"function\":{\"name\":\"open_page\","
            + "\"description\":\"跳到 App 里的页面\",\"parameters\":{\"type\":\"object\","
            + "\"properties\":{\"page\":{\"type\":\"string\",\"enum\":[\"store\",\"follow\",\"msg\",\"gh\",\"download\",\"settings\"]}},\"required\":[\"page\"]}}},"
            + "{\"type\":\"function\",\"function\":{\"name\":\"download_release\","
            + "\"description\":\"把某个仓库最新 Release 的 APK 送进下载队列\",\"parameters\":{\"type\":\"object\","
            + "\"properties\":{\"repo\":{\"type\":\"string\",\"description\":\"owner/repo，例如 topjohnwu/Magisk\"}},\"required\":[\"repo\"]}}},"
            + "{\"type\":\"function\",\"function\":{\"name\":\"search_music\","
            + "\"description\":\"搜音乐（网易云曲库），结果在界面出卡片、可直接播放。用户说听歌、找歌、放某首歌时用它。\","
            + "\"parameters\":{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\",\"description\":\"歌名或歌手\"}},\"required\":[\"query\"]}}},"
            + "{\"type\":\"function\",\"function\":{\"name\":\"kugou_playlists\","
            + "\"description\":\"打开用户自己的网易云歌单（要设置里登录网易云）。用户说我的歌单、网易云歌单、收藏的歌时用它。\","
            + "\"parameters\":{\"type\":\"object\",\"properties\":{},\"required\":[]}}},"
            + "{\"type\":\"function\",\"function\":{\"name\":\"kugou_playlist_songs\","
            + "\"description\":\"把用户网易云某个歌单里的歌拉出来出卡片。用户点名某个歌单（如我的喜欢、某某歌单）时用它。\","
            + "\"parameters\":{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\",\"description\":\"歌单名，可空=第一个歌单\"}},\"required\":[]}}},"
            + "{\"type\":\"function\",\"function\":{\"name\":\"installed_app\","
            + "\"description\":\"查用户手机上装了什么应用、版本号多少（本机 PackageManager 真数据）。问『我装的微信什么版本』『有没有装 X』时用它。\","
            + "\"parameters\":{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\",\"description\":\"应用名或包名，空则列最近 10 个\"}},\"required\":[]}}},"
            + "{\"type\":\"function\",\"function\":{\"name\":\"device_info\","
            + "\"description\":\"读本机机型、Android 版本、App 版本、可用存储\",\"parameters\":{\"type\":\"object\",\"properties\":{},\"required\":[]}}},"
            + "{\"type\":\"function\",\"function\":{\"name\":\"remember\","
            + "\"description\":\"把一段信息存进跨会话笔记（用户让你记住什么时用）\",\"parameters\":{\"type\":\"object\",\"properties\":{\"text\":{\"type\":\"string\"}},\"required\":[\"text\"]}}},"
            + "{\"type\":\"function\",\"function\":{\"name\":\"recall\","
            + "\"description\":\"读回之前存的笔记（最近 20 条）\",\"parameters\":{\"type\":\"object\",\"properties\":{},\"required\":[]}}}]";


    /** 思考过程回调（可选）。挂上就能看到模型吐的 reasoning 与工具调用行。 */
    public interface Sink {
        void onReason(String effortCn, String think);

        /** 模型要调工具了：line 形如「→ web_search  周杰伦 南宁 演唱会」。 */
        void onTool(String line);
    }

    /** 本地工具执行器（2.30.42）：由界面层实现，负责真正跑 web_search / web_fetch / 站内搜 / 跳页 / 取包。 */
    public interface ToolRunner {
        String run(String name, String args);
    }

    /** 让模型把一句话提炼成搜索关键词（搜不到时用它换词重搜）。 */
    public static void keywords(final Context ctx, final String q, final Callback cb) {
        chat(ctx, "把下面这句话提炼成仓库搜索关键词。只输出关键词本身（1-3 个英文单词，或者一个项目名），"
                + "不要引号、不要解释、不要句子、不要编号。\n原句：" + q, null, null, null, cb);
    }

    public static String base(Context c) {
        return DEFAULT_BASE;
    }

    public static String key(Context c) {
        return AiVault.deob(BUILTIN_KEY_OBF);
    }

    public static String model(Context c) {
        return DEFAULT_MODEL;
    }

    public static String effortCn(int e) {
        // 2.30.41：档位已不被发送，这里只剩界面标签；统一叫「深度」（模型默认满深度思考）
        return "深度";
    }

    public static String effortEn(int e) {
        if (e == EFFORT_HIGH) return "high";
        if (e == EFFORT_LOW) return "low";
        return "medium";
    }

    /**
     * 档位（2.30.38 修正）：**恒走 high**。
     *
     * <p>2.30.41 再修正：档位**根本不发**。实测同一题不传档位 → 推理 6946~37666 字符、
     * 答得最细；传 high → 13784；传 max → 772；传 low → 0 且答案错。
     * 也就是说显式高档反而被服务端当成上限压住，什么都不传才是模型自己的满深度。
     * 这个方法现在只用于界面显示一个「深度」标签。
     */
    public static int autoEffort(String prompt) {
        return EFFORT_HIGH;
    }

    public interface Callback {
        void onOk(String reply);

        void onErr(String message);
    }

    /** 两参快捷入口。 */
    public static void chat(final Context ctx, final String prompt, final String attach,
                            final String attachName, final Callback cb) {
        chat(ctx, prompt, attach, attachName, null, cb);
    }

    /** 带图片（2.30.30）：image_url 走 data URL，不上图床。 */
    public static void chat(final Context ctx, final String prompt, final String attach,
                            final String attachName, final String imageB64, final Callback cb) {
        chat(ctx, prompt, attach, attachName, imageB64, null, cb);
    }

    /** 带历史上下文（2.30.31）。 */
    public static void chat(final Context ctx, final String prompt, final String attach,
                            final String attachName, final String imageB64, final String history,
                            final Callback cb) {
        chat(ctx, prompt, attach, attachName, imageB64, history, null, cb);
    }

    /**
     * 全参数版（2.30.35）：多了 {@code sink}，能收到模型吐出来的思考过程。
     *
     * <p>2.30.38：正文里的 {@code <think>} 段也会被剥出来当思考（上游不吐 reasoning 时兜底）。
     */
    public static void chat(final Context ctx, final String prompt, final String attach,
                            final String attachName, final String imageB64, final String history,
                            final Sink sink, final Callback cb) {
        chat(ctx, prompt, attach, attachName, imageB64, history, null, sink, cb);
    }

    /**
     * 带工具执行器的全参数版（2.30.42）：模型可以自己调 web_search / web_fetch / search_repo /
     * open_page / download_release / installed_app / device_info / remember / recall，最多来回 4 轮，最后再要一次纯文本收尾。
     */
    public static void chat(final Context ctx, final String prompt, final String attach,
                            final String attachName, final String imageB64, final String history,
                            final ToolRunner runner, final Sink sink, final Callback cb) {
        JSONArray msgs = new JSONArray();
        try {
            JSONObject m0 = new JSONObject();
            m0.put("role", "system");
            m0.put("content", sysChat(history));
            msgs.put(m0);
            JSONObject m1 = new JSONObject();
            m1.put("role", "user");
            String userText = prompt == null ? "" : prompt;
            if (attach != null && !attach.trim().isEmpty()) {
                String nm = (attachName == null || attachName.isEmpty()) ? "附件" : attachName;
                userText = "【附件：" + nm + "】\n" + attach.trim()
                        + "\n\n我的问题：" + (userText.trim().isEmpty() ? "看看这个附件，说说要点。" : userText);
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
                iu.put("url", "data:image/jpeg;base64," + imageB64);
                pi.put("image_url", iu);
                parts.put(pi);
                m1.put("content", parts);
            } else {
                m1.put("content", userText);
            }
            msgs.put(m1);
        } catch (Throwable ignored) {
        }
        if (runner != null) agent(ctx, msgs, runner, sink, cb);
        else send(ctx, msgs, prompt, 2600, autoEffort(prompt), sink, cb);
    }

    /** 聊天用的 system（2.30.39：把当前时间、设备、版本喂进去，别再让模型回「我看不到时间」）。 */
    private static String sysChat(String history) {
        String now;
        try {
            now = new SimpleDateFormat("yyyy-MM-dd EEEE HH:mm", Locale.CHINA).format(new Date());
        } catch (Throwable e) {
            now = "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("你叫小G，是这个应用内置的助手（界面上那个 3D 小模型就是你）。"
                + "被问到身份/名字就说「我是小G」。回答短、直接、说人话，不客套、不铺垫、不复述问题。\n");
        sb.append("\n当前环境（用户问时间、日期、版本、机型，就直接报下面的，别说不看时间）：\n");
        sb.append("- 现在：").append(now).append("（Asia/Shanghai，UTC+8）\n");
        sb.append("- 应用：迅流下载 ").append(AppConfig.VERSION_NAME)
                .append("（versionCode ").append(AppConfig.VERSION_CODE).append("）\n");
        try {
            sb.append("- 设备：").append(android.os.Build.BRAND).append(" ")
                    .append(android.os.Build.MODEL).append(" / Android ")
                    .append(android.os.Build.VERSION.RELEASE).append("\n");
        } catch (Throwable ignored) {
        }
        sb.append("\n你有工具，可以真的去查（function calling，自己决定何时调）：\n");
        sb.append("web_search(搜索网页) / web_fetch(抓某个网页正文) / search_repo(站内搜 GitHub 仓库) / "
                + "open_page(跳页) / download_release(把 owner/repo 最新版送进下载)\n");
        sb.append("实时信息（今天天气、最新新闻、票价、演唱会时间、官网公告、版本发布）先 web_search，"
                + "摘要不够就挑一条链接 web_fetch 读原文，然后再答。查不到才说不确定。\n");
        sb.append("用户要软件、模块、插件、apk 想下装时用 search_repo；他只想要某个已知仓库的最新包时用 download_release。\n");
        sb.append("\n怎么答：\n");
        sb.append("1. 能给具体就给具体：年份、场次、城市、版本号、类名方法名、命令参数。\n");
        sb.append("2. 搜过还是没谱，才在结尾一句标不确定；不许拿「我不太敢打包票」当开头，也不许不查就说查不了。\n");
        sb.append("3. 用户问的是他自己手机上才有的东西（电量、装没装某应用、存储剩多少），就说你这儿读不到，让他看系统设置。\n");
        sb.append("4. 用户给图片或附件时先看内容再答，描述要具体（文字、界面元素、报错原文）。\n");
        sb.append("5. 工具结果里出现链接时，正文里可以带上原始链接（用纯文本，不要 markdown 语法）。\n");
        if (history != null && !history.trim().isEmpty()) {
            sb.append("\n最近几轮对话（接着聊，别复述、别总结）：\n").append(history.trim());
        }
        return sb.toString();
    }

    /**
     * 工具调用循环（2.30.42）：发请求 → 模型要工具 → 本地执行 → 回灌 → 再来，最多 3 轮。
     *
     * <p>和 DSH / DeepSeek Harness 那套是一个路子：模型只负责发起调用与读结果，
     * 真正的联网搜索、抓页面、站内搜、跳页、取包都由这个 App 执行。
     * 3 轮还没收敛就摘掉 tools 再要一次纯文本，逼它落成答案，不会无限转。
     */
    private static void agent(final Context ctx, final JSONArray baseMsgs, final ToolRunner runner,
                              final Sink sink, final Callback cb) {
        final Context app = ctx.getApplicationContext();
        final Handler ui = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override
            public void run() {
                String reply = null;
                String err = null;
                try {
                    String base = base(app);
                    if (!base.endsWith("/")) base = base + "/";
                    final String url = base + "chat/completions";
                    final String auth = key(app);
                    JSONArray msgs = new JSONArray(baseMsgs.toString());
                    final JSONArray tools = new JSONArray(TOOLS_JSON);
                    // 同一轮里模型常把同一个查询发两遍，缓存一下，别重复打网络也省时间
                    final java.util.HashMap<String, String> done = new java.util.HashMap<>();
                    for (int round = 0; round < 4 && reply == null && err == null; round++) {
                        JSONObject body = new JSONObject();
                        body.put("model", model(app));
                        body.put("messages", msgs);
                        body.put("temperature", 0.35);
                        body.put("max_tokens", 2600);
                        body.put("tools", tools);
                        body.put("tool_choice", "auto");
                        String[] res = postRetry(url, auth, body);
                        int code = Integer.parseInt(res[0]);
                        String raw = res[1] == null ? "" : res[1];
                        if (code < 200 || code >= 300) {
                            err = errText(code, raw);
                            break;
                        }
                        JSONObject o = new JSONObject(raw);
                        String lm = o.optString("model", "");
                        if (lm != null && !lm.isEmpty()) LAST_MODEL = lm;
                        JSONArray ch = o.optJSONArray("choices");
                        JSONObject c0 = ch == null ? null : ch.optJSONObject(0);
                        JSONObject msg = c0 == null ? null : c0.optJSONObject("message");
                        if (msg == null) {
                            err = "服务商回了空消息";
                            break;
                        }
                        String content = msg.optString("content", "");
                        String think = msg.optString("reasoning_content", "");
                        if (think.isEmpty()) think = msg.optString("reasoning", "");
                        if (content != null && content.contains("<think")) {
                            String[] sp = splitThink(content);
                            content = sp[1];
                            if (sp[0] != null && !sp[0].trim().isEmpty()) {
                                think = think.isEmpty() ? sp[0] : (think + "\n\n" + sp[0]);
                            }
                        }
                        if (!think.isEmpty()) {
                            final String th = think;
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (sink != null) sink.onReason("深度", th);
                                }
                            });
                        }
                        JSONArray tc = msg.optJSONArray("tool_calls");
                        if (tc == null || tc.length() == 0) {
                            reply = stripDsml(content);
                            break;
                        }
                        // 原样回填 assistant（带 tool_calls），再逐个执行、逐个回灌
                        msgs.put(new JSONObject(msg.toString()));
                        for (int i = 0; i < tc.length(); i++) {
                            JSONObject call = tc.optJSONObject(i);
                            String id = call == null ? "" : call.optString("id", "");
                            JSONObject fn = call == null ? null : call.optJSONObject("function");
                            final String name = fn == null ? "" : fn.optString("name", "");
                            String args = fn == null ? "{}" : fn.optString("arguments", "{}");
                            final String shown = name + "  " + briefArg(args);
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (sink != null) sink.onTool("→ " + shown);
                                }
                            });
                            String out;
                            String key0 = name + "|" + args;
                            if (done.containsKey(key0)) {
                                out = done.get(key0) + "\n（同一参数刚查过，直接复用上面的结果）";
                            } else {
                                try {
                                    out = runner.run(name, args);
                                } catch (Throwable e) {
                                    out = "工具执行失败：" + e;
                                }
                                if (out != null) done.put(key0, out);
                            }
                            if (out == null) out = "";
                            if (out.length() > 6000) out = out.substring(0, 6000) + "\n…（已截断）";
                            JSONObject tm = new JSONObject();
                            tm.put("role", "tool");
                            tm.put("tool_call_id", id);
                            tm.put("name", name);
                            tm.put("content", out);
                            msgs.put(tm);
                        }
                    }
                    if (reply == null && err == null) {
                        // 轮数用完：追加一条「禁止再调工具」的 system，并 tool_choice=none 逼它收成一段话。
                        // 实测：只摘掉 tools 会让这个模型吐出 <｜｜DSML｜｜ invoke ...> 原始标记，加这条 + none 才正常。
                        JSONObject stop = new JSONObject();
                        stop.put("role", "system");
                        stop.put("content", "工具轮次已用完，禁止再调用任何工具，只能根据上面已有的工具结果直接回答用户。");
                        msgs.put(stop);
                        JSONObject body = new JSONObject();
                        body.put("model", model(app));
                        body.put("messages", msgs);
                        body.put("temperature", 0.35);
                        body.put("max_tokens", 2600);
                        body.put("tools", tools);
                        body.put("tool_choice", "none");
                        String[] res = postRetry(url, auth, body);
                        int code = Integer.parseInt(res[0]);
                        String raw = res[1] == null ? "" : res[1];
                        if (code < 200 || code >= 300) {
                            err = errText(code, raw);
                        } else {
                            JSONObject o = new JSONObject(raw);
                            JSONArray ch = o.optJSONArray("choices");
                            JSONObject c0 = ch == null ? null : ch.optJSONObject(0);
                            JSONObject msg = c0 == null ? null : c0.optJSONObject("message");
                            String content = msg == null ? "" : msg.optString("content", "");
                            if (content != null && content.contains("<think")) content = splitThink(content)[1];
                            content = stripDsml(content);
                            reply = content;
                        }
                    }
                } catch (Throwable e) {
                    String m = String.valueOf(e.getMessage());
                    if (m == null || m.equals("null") || m.trim().isEmpty()) m = e.getClass().getSimpleName();
                    err = m;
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
        }, "ai-agent").start();
    }

    /** 去掉模型漏出来的 DSML 原始标记（形如 &lt;｜｜DSML｜｜invoke name="x"&gt;），免得正文里出现协议垃圾。 */
    private static String stripDsml(String s) {
        if (s == null) return "";
        String out = s;
        int guard = 0;
        while (guard++ < 20) {
            int a = out.indexOf("DSML");
            if (a < 0) break;
            int lt = out.lastIndexOf('<', a);
            int gt = out.indexOf('>', a);
            if (lt >= 0 && gt > a) out = out.substring(0, lt) + out.substring(gt + 1);
            else out = out.substring(0, a) + out.substring(a + 4);
        }
        return out.trim();
    }

    /** 参数摘要，给界面显示用（太长就截断，不换行）。 */
    private static String briefArg(String args) {
        if (args == null) return "";
        try {
            JSONObject o = new JSONObject(args);
            String q = o.optString("query", "");
            if (q.isEmpty()) q = o.optString("url", "");
            if (q.isEmpty()) q = o.optString("repo", "");
            if (q.isEmpty()) q = o.optString("page", "");
            if (!q.isEmpty()) return q.length() <= 70 ? q : q.substring(0, 70) + "…";
        } catch (Throwable ignored) {
        }
        String t = args.replace("\n", " ").trim();
        return t.length() <= 60 ? t : t.substring(0, 60) + "…";
    }

    /** HTTP 错误说人话（额度、鉴权、限流分开说）。 */
    private static String errText(int code, String raw) {
        String d = raw == null ? "" : raw;
        try {
            JSONObject o = new JSONObject(d);
            JSONObject e = o.optJSONObject("error");
            if (e != null && e.optString("message", "").length() > 0) d = e.optString("message");
        } catch (Throwable ignored) {
        }
        if (d.contains("额度") || d.contains("quota") || d.contains("balance")) {
            return "接口额度用完了：这个中转的通用分组（glm/kimi/qwen 这些）已经超限，"
                    + "换一个分组或者换官方 Key 再试。";
        }
        if (d.length() > 220) d = d.substring(0, 220) + "…";
        return "HTTP " + code + (d.isEmpty() ? "" : " · " + d);
    }

    /**
     * 把正文里的 &lt;think&gt;…&lt;/think&gt; 剥出来。返回 {思考, 正文}；没有思考段时返回 {null, 原文}。
     *
     * <p>2.30.38：上游（中转）普遍不肯吐 {@code reasoning_content}，思考卡就永远是空的。
     * 所以改成让模型把推理写在正文开头的 think 段里，客户端剥掉展示——
     * 还是同一次官方调用、同一个模型，不是本地另起一次。
     */
    static String[] splitThink(String raw) {
        if (raw == null) return new String[]{null, ""};
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?is)<(think|thinking|reasoning)>\\s*(.*?)\\s*</\\1>")
                .matcher(raw);
        String think = null;
        String body = raw;
        while (m.find()) {
            String t = m.group(2);
            think = (think == null ? t : think + "\n\n" + t);
            body = body.replace(m.group(0), "");
        }
        // 只有开标签没关标签：从 <think 到文末都算思考，正文留前半
        if (think == null && body.contains("<think")) {
            int i = body.indexOf("<think");
            int j = body.indexOf("</think");
            if (j < 0) j = body.indexOf("</thinking");
            if (j > i) {
                think = body.substring(body.indexOf(">", i) + 1, j);
                body = body.substring(0, i) + body.substring(body.indexOf(">", j) + 1);
            }
        }
        if (think != null) think = think.trim();
        if (body != null) body = body.replaceAll("(?i)</?(think|thinking|reasoning)>", "").trim();
        if (body != null && body.startsWith(">")) body = body.substring(1).trim();
        return new String[]{think, body == null ? "" : body};
    }

    /**
     * 真正发请求：一次调用，失败按需降级。
     *
     * @param promptForEffort 只用于日志语义，档位由调用方传 effort
     */
    private static void send(final Context ctx, final JSONArray msgs, final String promptForEffort,
                             final int maxTokens, final int effort, final Sink sink,
                             final Callback cb) {
        final Context app = ctx.getApplicationContext();
        final Handler ui = new Handler(Looper.getMainLooper());
        final String effortCn = effortCn(effort);
        new Thread(new Runnable() {
            @Override
            public void run() {
                String reply = null;
                String think = null;
                String err = null;
                try {
                    String base = base(app);
                    if (!base.endsWith("/")) base = base + "/";
                    String url = base + "chat/completions";
                    String auth = key(app);

                    JSONObject body = new JSONObject();
                    body.put("model", model(app));
                    body.put("messages", msgs);
                    body.put("temperature", 0.35);
                    body.put("max_tokens", maxTokens);
                    // 2.30.41：**不发 reasoning_effort**，让服务端走模型自己的默认深度。
                    // 实测（同题同服务商）：不传 → 推理 6946~37666 字符、答得最细；
                    // 传 high → 13784；传 max → 772；传 low → 0 且答错（把 UNSPECIFIED 说成"会布局全部 item"）。
                    // 也就是说低/中档是关思考，显式高档反而被服务端当成上限压住，什么都不传最深。
                    String[] res = postRetry(url, auth, body);
                    int code = Integer.parseInt(res[0]);
                    String raw = res[1] == null ? "" : res[1];
                    if (code >= 200 && code < 300) {
                        JSONObject o = new JSONObject(raw);
                        String lm = o.optString("model", "");
                        if (lm != null && !lm.isEmpty()) LAST_MODEL = lm;
                        JSONArray ch = o.optJSONArray("choices");
                        if (ch != null && ch.length() > 0) {
                            JSONObject c0 = ch.optJSONObject(0);
                            JSONObject msg = c0 == null ? null : c0.optJSONObject("message");
                            if (msg != null) {
                                reply = msg.optString("content", null);
                                think = msg.optString("reasoning_content", "");
                                if (think.isEmpty()) think = msg.optString("reasoning", "");
                                if (think.isEmpty()) think = null;
                                // 上游不吐 reasoning 时，模型自己写的 <think> 就是思考过程
                                if (reply != null && reply.contains("<think")) {
                                    String[] sp = splitThink(reply);
                                    reply = sp[1];
                                    if (sp[0] != null && !sp[0].trim().isEmpty()) {
                                        think = (think == null || think.trim().isEmpty())
                                                ? sp[0] : (think + "\n\n" + sp[0]);
                                    }
                                }
                            }
                        }
                        if ((reply == null || reply.trim().isEmpty())
                                && (think == null || think.trim().isEmpty())) {
                            err = "服务商回了空内容（模型名或 Key 可能不对）";
                        } else if (reply == null || reply.trim().isEmpty()) {
                            reply = think;
                        }
                    } else {
                        String d = raw;
                        try {
                            JSONObject o = new JSONObject(raw);
                            JSONObject e = o.optJSONObject("error");
                            if (e != null && e.optString("message", "").length() > 0) d = e.optString("message");
                        } catch (Throwable ignored) {
                        }
                        if (d.contains("额度") || d.contains("quota") || d.contains("balance")) {
                            err = "接口额度用完了：这个中转的通用分组（glm/kimi/qwen 这些）已经超限，"
                                    + "换一个分组或者换官方 Key 再试。";
                        } else {
                            if (d.length() > 220) d = d.substring(0, 220) + "…";
                            err = "HTTP " + code + (d.isEmpty() ? "" : " · " + d);
                        }
                    }
                } catch (Throwable e) {
                    String m = String.valueOf(e.getMessage());
                    if (m == null || m.equals("null") || m.trim().isEmpty()) m = e.getClass().getSimpleName();
                    err = m;
                }
                final String fReply = reply;
                final String fErr = err;
                final String fThink = think;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (sink != null && fThink != null && !fThink.trim().isEmpty()) {
                            sink.onReason(effortCn, fThink);
                        }
                        if (fErr != null) cb.onErr(fErr);
                        else cb.onOk(fReply);
                    }
                });
            }
        }, "ai-chat").start();
    }

    /**
     * 带重试的 post（2.30.43）：连不上 / 连接被 abort / 读超时都算可重试，
     * 退避 1.2s、2.4s 各试一次，最多 3 次。HTTP 非 2xx 不重试（那是服务端明确答复）。
     */
    private static String[] postRetry(String url, String auth, JSONObject body) throws Exception {
        Exception last = null;
        for (int i = 0; i < 3; i++) {
            try {
                return post(url, auth, body);
            } catch (Exception e) {
                last = e;
                try {
                    Thread.sleep(1200L * (i + 1));
                } catch (Throwable ignored) {
                }
            }
        }
        throw last == null ? new Exception("网络失败") : last;
    }

    /**
     * 打一次请求，返回 {HTTP 码, 响应正文}。
     *
     * <p>读超时 200 秒：不传档位让模型自己决定思考深度时，长推理实测跑过 53 秒，120 秒也能被顶到。
     */
    private static String[] post(String url, String auth, JSONObject body) throws Exception {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection(java.net.Proxy.NO_PROXY);
            c.setRequestMethod("POST");
            c.setConnectTimeout(15000);
            c.setReadTimeout(200000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setRequestProperty("Authorization", "Bearer " + auth);
            // 2.30.43：不走 keep-alive。手机挂 VPN（Clash 之类 fake-IP）时复用连接会被中途 abort，
            // 报「Software caused connection abort」就是它。
            c.setRequestProperty("Connection", "close");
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
            return new String[]{String.valueOf(code), sb.toString()};
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
