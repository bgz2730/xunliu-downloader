package com.xunliu.downloader;

import android.content.Context;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 配置导出 / 导入 + 与 Obtainium 互通（2.29.0）。
 *
 * <p>两个来源都写在一起，因为它们的核心是同一件事：<b>把"要关注哪些仓库"从一个设备搬到另一个设备</b>。
 *
 * <ul>
 *   <li>自己的格式：{@code {"format":"gitapp-config","version":1,"settings":{...},"follows":[{"full":"owner/repo"}]}}
 *       —— settings 只存偏好（主题/加速/自动检查/线程数…），<b>不含任何令牌与账号</b>；</li>
 *   <li>Obtainium 格式：{@code {"apps":[{"id":"pkg","url":"https://github.com/owner/repo", ...}], ...}}
 *       —— 只认 github.com 精确主机与合法 owner/repo，{@code settings} 整段忽略（可能带凭据）。</li>
 * </ul>
 *
 * 导入是"并集"：不会删掉你现有的关注，也不会覆盖同名仓库的信息；设置项逐条改，坏值跳过。
 */
final class ConfigIO {

    private static final String FORMAT = "gitapp-config";

    private ConfigIO() {
    }

    // ------------------------------------------------------------------ 导出

    static String exportJson(Context c) {
        JSONObject root = new JSONObject();
        try {
            root.put("format", FORMAT);
            root.put("version", 1);
            root.put("app", "gitapp");
            root.put("appVersion", AppConfig.VERSION_NAME);
            root.put("exportedAt", System.currentTimeMillis());

            JSONObject st = new JSONObject();
            st.put("dark", Prefs.dark(c));
            st.put("style", Prefs.style(c));
            st.put("anim", Prefs.animOn(c));
            st.put("accel", Prefs.accel(c));
            st.put("autoCheck", Prefs.autoCheck(c));
            st.put("notifyFollow", Prefs.notifyFollow(c));
            st.put("wifiOnly", Prefs.wifiOnly(c));
            st.put("autoCache", Prefs.autoCache(c));
            st.put("autoInstall", Prefs.autoInstall(c));
            st.put("autoUnpack", Prefs.autoUnpack(c));
            st.put("threads", Prefs.threads(c));
            st.put("dlMax", Prefs.dlMax(c));
            st.put("recSort", Prefs.recSort(c));
            root.put("settings", st);

            JSONArray fs = new JSONArray();
            List<Follows.Item> all = Follows.all(c);
            if (all != null) {
                for (Follows.Item it : all) {
                    if (it == null || TextUtils.isEmpty(it.full)) continue;
                    JSONObject o = new JSONObject();
                    o.put("full", it.full);
                    o.put("name", it.name == null ? "" : it.name);
                    fs.put(o);
                }
            }
            root.put("follows", fs);
        } catch (Throwable ignored) {
        }
        return root.toString();
    }

    /** 写到 Download 目录，返回文件路径；失败返回 null。 */
    static String writeFile(Context c) {
        try {
            File dir = new File(android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_DOWNLOADS).getAbsolutePath());
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, "gitapp-config.json");
            FileOutputStream out = new FileOutputStream(f);
            out.write(exportJson(c).getBytes("UTF-8"));
            out.flush();
            out.close();
            return f.getAbsolutePath();
        } catch (Throwable t) {
            return null;
        }
    }

    // ------------------------------------------------------------------ 导入

    /** 返回给人看的一句话结果；解析不了返回 null。 */
    static String importJson(Context c, String text) {
        if (TextUtils.isEmpty(text)) return null;
        String s = text.trim();
        int a = s.indexOf('{');
        int b = s.lastIndexOf('}');
        if (a < 0 || b <= a) return null;
        JSONObject root;
        try {
            root = new JSONObject(s.substring(a, b + 1));
        } catch (Throwable t) {
            return null;
        }
        int added = 0;
        int settings = 0;
        // 1) 自己的格式
        if (FORMAT.equals(root.optString("format"))) {
            JSONObject st = root.optJSONObject("settings");
            if (st != null) settings = applySettings(c, st);
            JSONArray fs = root.optJSONArray("follows");
            added = addFollows(c, fs, "full");
        } else if (root.optJSONArray("apps") != null) {
            // 2) Obtainium
            added = addFollows(c, root.optJSONArray("apps"), "url");
        } else {
            return null;
        }
        if (added == 0 && settings == 0) return "没有可导入的内容（可能都已经有了）";
        return "已导入：" + (settings > 0 ? settings + " 项设置" : "设置未变")
                + " · 关注新增 " + added + " 个";
    }

    private static int applySettings(Context c, JSONObject st) {
        int n = 0;
        try {
            if (st.has("dark")) {
                Prefs.setDark(c, st.optBoolean("dark"));
                n++;
            }
            if (st.has("style")) {
                String v = st.optString("style");
                if ("aurora".equals(v) || "liquid".equals(v)) {
                    Prefs.setStyle(c, v);
                    n++;
                }
            }
            if (st.has("anim")) { Prefs.setAnimOn(c, st.optBoolean("anim")); n++; }
            if (st.has("accel")) { Prefs.setAccel(c, st.optBoolean("accel")); n++; }
            if (st.has("autoCheck")) { Prefs.setAutoCheck(c, st.optBoolean("autoCheck")); n++; }
            if (st.has("notifyFollow")) { Prefs.setNotifyFollow(c, st.optBoolean("notifyFollow")); n++; }
            if (st.has("wifiOnly")) { Prefs.setWifiOnly(c, st.optBoolean("wifiOnly")); n++; }
            if (st.has("autoCache")) { Prefs.setAutoCache(c, st.optBoolean("autoCache")); n++; }
            if (st.has("autoInstall")) { Prefs.setAutoInstall(c, st.optBoolean("autoInstall")); n++; }
            if (st.has("autoUnpack")) { Prefs.setAutoUnpack(c, st.optBoolean("autoUnpack")); n++; }
            if (st.has("threads")) {
                int t = st.optInt("threads", 0);
                if (t >= 1 && t <= 16) { Prefs.setThreads(c, t); n++; }
            }
            if (st.has("dlMax")) {
                int d = st.optInt("dlMax", 0);
                if (d >= 1 && d <= 6) { Prefs.setDlMax(c, d); n++; }
            }
            if (st.has("recSort")) { Prefs.setRecSort(c, st.optString("recSort")); n++; }
            Prefs.apply(c);
        } catch (Throwable ignored) {
        }
        return n;
    }

    /** 从数组里按 key 取仓库地址，并进关注列表（已存在的不动）。 */
    private static int addFollows(Context c, JSONArray arr, String key) {
        if (arr == null) return 0;
        List<String> fulls = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String raw = o.optString(key, "");
            String full = "full".equals(key) ? raw : LinkParse.parse(raw);
            if (TextUtils.isEmpty(full)) continue;
            if (!full.contains("/")) continue;
            if (Follows.is(c, full)) continue;
            fulls.add(full);
        }
        int added = 0;
        for (String full : fulls) {
            try {
                int cut = full.indexOf('/');
                if (cut <= 0 || cut >= full.length() - 1) continue;
                Repo r = Repo.of(full, "");
                r.owner = full.substring(0, cut);
                r.name = full.substring(cut + 1);
                if (!Follows.toggle(c, r, "")) continue;   // toggle 在「不存在」时就是新增
                added++;
            } catch (Throwable ignored) {
            }
        }
        return added;
    }
}
