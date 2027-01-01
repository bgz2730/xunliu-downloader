package com.xunliu.downloader;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * AI 聊天记录（2.30.28）。
 *
 * <p>要求是「不自动删除」：所以这里**没有任何裁剪逻辑** —— 只有用户在面板上点「清空记录」才清。
 * 文件 {@code files/ai_chat.json}，一行一个 JSON 对象组成的数组，落盘用原子替换（写 .tmp 再 rename），
 * 半路被杀不会留半截坏文件。
 *
 * <p>读取时只回最近 {@link #TAIL} 条给 UI（几千条一次性塞进 LinearLayout 会卡），
 * 但**文件里一条不丢**。
 */
public final class AiStore {

    /** UI 一次最多渲染多少条（数据不删，只是不全部铺出来）。 */
    public static final int TAIL = 200;

    private static final String FILE = "ai_chat.json";

    private AiStore() {
    }

    private static File file(Context c) {
        return new File(c.getFilesDir(), FILE);
    }

    /** 追加一条。role = "user" / "ai"。file 可为空。 */
    public static synchronized void append(Context c, String role, String text, String fileName) {
        if (text == null) text = "";
        try {
            JSONArray arr = all(c);
            JSONObject o = new JSONObject();
            o.put("role", role);
            o.put("text", text);
            o.put("t", System.currentTimeMillis());
            if (fileName != null && !fileName.isEmpty()) o.put("file", fileName);
            arr.put(o);
            write(c, arr);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 追加一条「站内搜索候选卡」（2.30.32）。
     *
     * <p>为什么要把卡片也落盘：之前候选卡只是界面上的 View，面板一关（或点进仓库主页再回来）
     * 整段重建时只从文本历史恢复，候选就没了 —— 用户看到的就是「返回后搜出来的资源不见了」。
     * 现在卡片作为一条 {"role":"ai","card":"repos"} 记录存下来，重开面板照样能点下载。
     */
    public static synchronized void appendCard(Context c, String keyword, JSONArray repos) {
        if (repos == null || repos.length() == 0) return;
        try {
            JSONArray arr = all(c);
            JSONObject o = new JSONObject();
            o.put("role", "ai");
            o.put("card", "repos");
            o.put("kw", keyword == null ? "" : keyword);
            o.put("repos", repos);
            o.put("t", System.currentTimeMillis());
            arr.put(o);
            write(c, arr);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 追加一条「音乐卡」（2.30.384）。
     *
     * <p>以前只有站内搜索的候选卡落盘，音乐卡（小G 搜歌 / 酷狗我的歌单 / 歌单里的歌）只活在 View 里
     * —— 面板一关再进来，卡片跟着没了，只剩一句「搜到 N 首」。现在按
     * {@code {"role":"ai","card":"music","kw":…,"kg":true,"items":[…]}} 存下来，重开面板照样能点播放。
     */
    public static synchronized void appendMusicCard(Context c, String kw, boolean kgList,
                                                   java.util.List<MediaClient.Item> items) {
        if (items == null || items.isEmpty()) return;
        try {
            JSONArray arr = all(c);
            JSONObject o = new JSONObject();
            o.put("role", "ai");
            o.put("card", "music");
            o.put("kw", kw == null ? "" : kw);
            o.put("kg", kgList);
            JSONArray its = new JSONArray();
            for (MediaClient.Item it : items) {
                if (it == null) continue;
                JSONObject x = new JSONObject();
                x.put("id", it.id == null ? "" : it.id);
                x.put("title", it.title == null ? "" : it.title);
                x.put("sub", it.sub == null ? "" : it.sub);
                x.put("extra", it.extra == null ? "" : it.extra);
                x.put("cover", it.cover == null ? "" : it.cover);
                x.put("singer", it.singer == null ? "" : it.singer);
                its.put(x);
            }
            if (its.length() == 0) return;
            o.put("items", its);
            o.put("t", System.currentTimeMillis());
            arr.put(o);
            write(c, arr);
        } catch (Throwable ignored) {
        }
    }

    /** 全部记录（文件坏了就返回空数组，不抛）。 */
    public static synchronized JSONArray all(Context c) {
        JSONArray out = new JSONArray();
        File f = file(c);
        if (!f.exists() || f.length() <= 0) return out;
        try {
            byte[] buf = new byte[(int) f.length()];
            FileInputStream in = new FileInputStream(f);
            int n = in.read(buf);
            in.close();
            String s = new String(buf, 0, n, StandardCharsets.UTF_8);
            JSONArray arr = new JSONArray(s);
            return arr;
        } catch (Throwable e) {
            return out;
        }
    }

    /** 最近 TAIL 条（保持时间顺序）。 */
    public static JSONArray tail(Context c) {
        JSONArray all = all(c);
        JSONArray out = new JSONArray();
        int from = Math.max(0, all.length() - TAIL);
        for (int i = from; i < all.length(); i++) {
            try {
                out.put(all.get(i));
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    public static synchronized void clear(Context c) {
        try {
            File f = file(c);
            if (f.exists() && !f.delete()) {
                FileOutputStream o = new FileOutputStream(f);
                o.write("[]".getBytes(StandardCharsets.UTF_8));
                o.close();
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 给模型的上下文（2.30.31）：最近 {@code n} 条压成 "用户：… / 助手：…"。
     *
     * <p>{@code skipLast} 是刚发出去的那条 —— 它已经作为本轮 prompt 走了，别重复塞。
     * 单条超过 400 字截断，免得几轮问答就把上下文顶爆。
     */
    public static String recentText(Context c, int n, int skipLast) {
        JSONArray all = all(c);
        int end = Math.max(0, all.length() - Math.max(0, skipLast));
        int from = Math.max(0, end - n);
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < end; i++) {
            JSONObject o = all.optJSONObject(i);
            if (o == null) continue;
            String role = "user".equals(o.optString("role")) ? "用户" : "助手";
            String t = o.optString("text", "").replace('\n', ' ').trim();
            if (t.isEmpty() && "music".equals(o.optString("card"))) {
                JSONArray its = o.optJSONArray("items");
                StringBuilder list = new StringBuilder();
                if (its != null) {
                    for (int k = 0; k < its.length() && k < 5; k++) {
                        JSONObject r = its.optJSONObject(k);
                        if (r == null) continue;
                        if (list.length() > 0) list.append("、");
                        list.append(r.optString("title", ""));
                    }
                }
                t = (o.optBoolean("kg", false) ? "酷狗歌单卡：「" : "搜歌卡「")
                        + o.optString("kw", "") + "」列出：" + list;
            }
            if (t.isEmpty() && "repos".equals(o.optString("card"))) {
                JSONArray reps = o.optJSONArray("repos");
                StringBuilder list = new StringBuilder();
                if (reps != null) {
                    for (int k = 0; k < reps.length() && k < 5; k++) {
                        JSONObject r = reps.optJSONObject(k);
                        if (r == null) continue;
                        if (list.length() > 0) list.append("、");
                        list.append(r.optString("full", ""));
                    }
                }
                t = "站内搜「" + o.optString("kw", "") + "」结果：" + list;
            }
            if (t.isEmpty()) continue;
            if (t.length() > 400) t = t.substring(0, 400) + "…";
            sb.append(role).append('：').append(t).append('\n');
        }
        return sb.toString().trim();
    }

    public static int count(Context c) {
        return all(c).length();
    }

    private static void write(Context c, JSONArray arr) throws Exception {
        File f = file(c);
        File tmp = new File(c.getFilesDir(), FILE + ".tmp");
        FileOutputStream o = new FileOutputStream(tmp);
        o.write(arr.toString().getBytes(StandardCharsets.UTF_8));
        o.flush();
        o.close();
        if (f.exists() && !f.delete()) {
            FileOutputStream o2 = new FileOutputStream(f);
            o2.write(arr.toString().getBytes(StandardCharsets.UTF_8));
            o2.flush();
            o2.close();
            tmp.delete();
            return;
        }
        if (!tmp.renameTo(f)) {
            FileOutputStream o3 = new FileOutputStream(f);
            o3.write(arr.toString().getBytes(StandardCharsets.UTF_8));
            o3.flush();
            o3.close();
            tmp.delete();
        }
    }
}
