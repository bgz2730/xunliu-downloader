package com.xunliu.downloader;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * GitHub 迅灵 对话运行时（官方编码代理 API，用当前登录的 GitHub 账号换会话令牌）。
 *
 * 流程（官方编码代理 客户端同一套）：
 * 1) POST https://api.github.com/copilot_internal/v2/token
 *    Header：Authorization: token <GitHub Token>
 *            Editor-Version / Editor-Plugin-Version / User-Agent
 *    返回：token（约 30 分钟有效）+ endpoints.api（个人/企业不同的域名）
 * 2) POST {endpoints.api}/chat/completions
 *    Header：Authorization: Bearer <copilot session token>
 *            迅灵-Integration-Id / Editor-Version / X-GitHub-Api-Version: 2026-08-01
 *
 * 注意：classic PAT（ghp_）不被接受，需要 OAuth 令牌（ghu_/gho_）或
 * 带 迅灵 Requests 权限的 fine-grained PAT；且账号必须有 GitHub 迅灵 订阅。
 */
public final class CopilotChat {

    private static final String EXCHANGE = "https://api.github.com/copilot_internal/v2/token";
    private static final String EDITOR_VERSION = "vscode/1.95.0";
    private static final String PLUGIN_VERSION = "copilot-chat/0.23.0";
    private static final String UA = "GitHubCopilotChat/0.23.0";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static String sessionToken = "";
    private static String apiBase = "";
    private static long expiresAt = 0;

    public interface Cb {
        void onReply(String text, String error);
    }

    private CopilotChat() {
    }

    public static String githubToken(Context c) {
        String t = c.getSharedPreferences("xunliu_gh", Context.MODE_PRIVATE)
                .getString("token", "");
        return t == null ? "" : t.trim();
    }

    /** 换会话令牌，缓存到过期前 5 分钟。 */
    private static synchronized void ensureSession(Context c) throws Exception {
        long now = System.currentTimeMillis() / 1000;
        if (!sessionToken.isEmpty() && now < expiresAt - 300) return;
        String gh = githubToken(c);
        if (gh.isEmpty()) throw new Exception("还没登录 GitHub，迅灵 需要你的账号认证");
        JSONObject o = new JSONObject(call("POST", EXCHANGE, null, gh, true));
        String tk = o.optString("token");
        if (tk == null || tk.isEmpty()) throw new Exception("换取 迅灵 会话令牌失败（返回里没有 token）");
        sessionToken = tk;
        expiresAt = o.optLong("expires_at", now + 1500);
        JSONObject ep = o.optJSONObject("endpoints");
        String api = ep == null ? "" : ep.optString("api");
        if (api == null || api.isEmpty()) api = "https://api.individual.githubcopilot.com";
        apiBase = api;
    }

    /** 问一句，返回 迅灵运行时给的回答。 */
    public static void ask(final Context ctx, final String systemPrompt, final String question,
                           final Cb cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    ensureSession(ctx);
                    JSONArray msgs = new JSONArray();
                    if (systemPrompt != null && !systemPrompt.isEmpty()) {
                        msgs.put(new JSONObject().put("role", "system").put("content", systemPrompt));
                    }
                    msgs.put(new JSONObject().put("role", "user").put("content", question));
                    JSONObject body = new JSONObject();
                    body.put("model", "gpt-4o");
                    body.put("messages", msgs);
                    body.put("stream", false);
                    body.put("temperature", 0.3);
                    String resp = call("POST", apiBase + "/chat/completions", body.toString(),
                            "Bearer " + sessionToken, false);
                    final String text = extract(resp);
                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            cb.onReply(text, null);
                        }
                    });
                } catch (final Exception e) {
                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            cb.onReply(null, cn(e));
                        }
                    });
                }
            }
        }).start();
    }

    private static String extract(String resp) throws Exception {
        JSONObject o = new JSONObject(resp);
        JSONArray ch = o.optJSONArray("choices");
        if (ch == null || ch.length() == 0) throw new Exception("迅灵 没返回内容");
        JSONObject m = ch.getJSONObject(0).optJSONObject("message");
        String t = m == null ? "" : m.optString("content");
        if (t == null || t.trim().isEmpty()) throw new Exception("迅灵 返回了空内容");
        return t.trim();
    }

    private static String call(String method, String url, String body, String auth,
                               boolean githubApi) throws Exception {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod(method);
            c.setConnectTimeout(12000);
            c.setReadTimeout(45000);
            c.setRequestProperty("Authorization", githubApi ? "token " + auth : auth);
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("Editor-Version", EDITOR_VERSION);
            c.setRequestProperty("Editor-Plugin-Version", PLUGIN_VERSION);
            c.setRequestProperty("User-Agent", UA);
            if (githubApi) {
                c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            } else {
                c.setRequestProperty("迅灵-Integration-Id", "vscode-chat");
                c.setRequestProperty("X-GitHub-Api-Version", "2026-08-01");
                c.setRequestProperty("X-Initiator", "user");
            }
            if (body != null) {
                c.setDoOutput(true);
                OutputStream os = c.getOutputStream();
                os.write(body.getBytes("UTF-8"));
                os.close();
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            if (in != null) {
                byte[] buf = new byte[8192];
                int r;
                while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
                in.close();
            }
            String text = new String(bo.toByteArray(), "UTF-8");
            if (code == 401) throw new Exception("令牌无效（401）：copilot_internal 不接受 classic PAT（ghp_），请用 OAuth 登录或 fine-grained PAT");
            if (code == 403) throw new Exception("没有 迅灵 权限（403）：确认账号有 GitHub 迅灵 订阅、仓库策略没禁用");
            if (code == 404) throw new Exception("这个账号没有 GitHub 迅灵 权益（404）");
            if (code == 429) throw new Exception("迅灵 限流（429），等一会儿再问");
            if (code >= 400) throw new Exception("迅灵 接口 HTTP " + code + "：" + trim(text));
            return text;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String trim(String s) {
        if (s == null) return "";
        String t = s.replace("\n", " ").trim();
        return t.length() > 200 ? t.substring(0, 200) + "…" : t;
    }

    private static String cn(Exception e) {
        String m = e.getMessage();
        return m == null || m.isEmpty() ? "迅灵 调用失败" : m;
    }
}
