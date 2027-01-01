package com.xunliu.downloader;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.StatFs;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * AI 面板的本地工具执行器（2.30.42；2.30.44 加本机工具；2.30.45 修重复定义）。
 *
 * <p>模型用 OpenAI function calling 发起调用，这里同步执行、把结果当 {@code role:"tool"}
 * 消息回灌给它。跑在后台线程，所以内部用 CountDownLatch 等异步回调，永不在主线程阻塞。
 */
public final class AiTools {

    private AiTools() {
    }

    /** 执行一个工具，返回给模型看的纯文本结果。永不抛异常。 */
    public static String run(Context ctx, String name, String argsJson) {
        try {
            if ("web_search".equals(name)) return webSearch(arg(argsJson, "query"));
            if ("web_fetch".equals(name)) return webFetch(arg(argsJson, "url"));
            if ("search_repo".equals(name)) return describeRepos(repoList(arg(argsJson, "query")), arg(argsJson, "query"));
            if ("search_music".equals(name)) return describeMusic(musicList(arg(argsJson, "query")), arg(argsJson, "query"));
            if ("installed_app".equals(name)) return installedApp(ctx, arg(argsJson, "query"));
            if ("device_info".equals(name)) return deviceInfo(ctx);
            if ("remember".equals(name)) return remember(ctx, arg(argsJson, "text"));
            if ("recall".equals(name)) return recall(ctx);
            return "没有这个工具：" + name;
        } catch (Throwable e) {
            String m = String.valueOf(e.getMessage());
            return "工具执行失败（" + name + "）：" + (m == null || m.equals("null") ? e.getClass().getSimpleName() : m);
        }
    }

    private static String arg(String argsJson, String key) {
        try {
            JSONObject o = new JSONObject(argsJson == null || argsJson.trim().isEmpty() ? "{}" : argsJson);
            String v = o.optString(key, "");
            return v == null ? "" : v.trim();
        } catch (Throwable e) {
            return "";
        }
    }

    private static String cut(String s, int max) {
        if (s == null) return "";
        s = s.trim();
        return s.length() <= max ? s : s.substring(0, max) + "\n…（已截断）";
    }

    // ------------------------------------------------------------ 本机

    /**
     * 本机装了什么：按应用名或包名模糊匹配，返回 应用名 / 包名 / versionName / versionCode / 是否系统应用。
     * 这是这个 App 的主场——它本来就管应用，模型能读到真数据，不用猜。
     */
    private static String installedApp(Context ctx, String query) {
        if (ctx == null) return "没有上下文，读不到本机应用";
        try {
            android.content.pm.PackageManager pm = ctx.getPackageManager();
            List<PackageInfo> list = pm.getInstalledPackages(0);
            String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
            StringBuilder sb = new StringBuilder();
            sb.append("本机共 ").append(list.size()).append(" 个包")
                    .append(q.isEmpty() ? "，列前 10 个：\n" : "，匹配「" + query + "」：\n");
            int hit = 0;
            for (PackageInfo pi : list) {
                String pkg = pi.packageName == null ? "" : pi.packageName;
                String label = pkg;
                boolean sys = false;
                try {
                    ApplicationInfo ai = pi.applicationInfo;
                    if (ai != null) {
                        CharSequence cs = pm.getApplicationLabel(ai);
                        if (cs != null) label = cs.toString();
                        sys = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                    }
                } catch (Throwable ignored) {
                }
                if (!q.isEmpty()
                        && !label.toLowerCase(Locale.ROOT).contains(q)
                        && !pkg.toLowerCase(Locale.ROOT).contains(q)) continue;
                if (hit++ >= 10) break;
                sb.append("- ").append(label).append("（").append(pkg).append("） v")
                        .append(pi.versionName == null ? "?" : pi.versionName)
                        .append(" / vc").append(pi.versionCode)
                        .append(sys ? " · 系统应用" : "").append("\n");
            }
            if (hit == 0) sb.append("（没匹配到，换个名字或直接给包名）\n");
            return cut(sb.toString(), 2500);
        } catch (Throwable e) {
            return "读本机应用失败：" + e;
        }
    }

    /** 设备实况：机型、系统、App 版本、可用存储。 */
    private static String deviceInfo(Context ctx) {
        StringBuilder sb = new StringBuilder();
        try {
            sb.append("机型：").append(Build.BRAND).append(" ").append(Build.MODEL).append("\n");
            sb.append("系统：Android ").append(Build.VERSION.RELEASE)
                    .append("（API ").append(Build.VERSION.SDK_INT).append("） / ")
                    .append(Build.MANUFACTURER).append("\n");
            sb.append("App：迅流下载 ").append(AppConfig.VERSION_NAME)
                    .append("（versionCode ").append(AppConfig.VERSION_CODE).append("）\n");
        } catch (Throwable ignored) {
        }
        try {
            if (ctx != null) {
                StatFs st = new StatFs(ctx.getFilesDir().getAbsolutePath());
                sb.append("存储：可用 ")
                        .append(android.text.format.Formatter.formatFileSize(ctx, st.getAvailableBytes()))
                        .append(" / 共 ")
                        .append(android.text.format.Formatter.formatFileSize(ctx, st.getTotalBytes()))
                        .append("\n");
            }
        } catch (Throwable ignored) {
        }
        return sb.toString().trim();
    }

    // ------------------------------------------------------------ 笔记

    /** 存一条跨会话笔记，落 files/ai_notes.json，最多留 200 条。 */
    private static synchronized String remember(Context ctx, String text) {
        if (ctx == null) return "没有上下文，存不了";
        if (text == null || text.trim().isEmpty()) return "内容为空";
        try {
            File f = notesFile(ctx);
            JSONArray arr = readNotes(f);
            JSONObject o = new JSONObject();
            o.put("t", System.currentTimeMillis());
            o.put("v", text.trim());
            arr.put(o);
            int from = Math.max(0, arr.length() - 200);
            JSONArray keep = new JSONArray();
            for (int i = from; i < arr.length(); i++) keep.put(arr.optJSONObject(i));
            java.io.FileOutputStream fo = new java.io.FileOutputStream(f);
            fo.write(keep.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            fo.close();
            return "记下了（当前 " + keep.length() + " 条）";
        } catch (Throwable e) {
            return "记笔记失败：" + e;
        }
    }

    /** 读回笔记，最近 20 条。 */
    private static synchronized String recall(Context ctx) {
        if (ctx == null) return "没有上下文，读不了";
        try {
            JSONArray arr = readNotes(notesFile(ctx));
            if (arr.length() == 0) return "还没有笔记";
            StringBuilder sb = new StringBuilder("笔记：\n");
            int from = Math.max(0, arr.length() - 20);
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("MM-dd HH:mm", Locale.CHINA);
            for (int i = from; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                sb.append("- ").append(f.format(new java.util.Date(o.optLong("t", 0)))).append(" ")
                        .append(o.optString("v", "")).append("\n");
            }
            return cut(sb.toString(), 2500);
        } catch (Throwable e) {
            return "读笔记失败：" + e;
        }
    }

    private static File notesFile(Context ctx) {
        return new File(ctx.getFilesDir(), "ai_notes.json");
    }

    private static JSONArray readNotes(File f) {
        try {
            if (!f.exists() || f.length() == 0) return new JSONArray();
            byte[] b = new byte[(int) Math.min(f.length(), 512 * 1024)];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int n = in.read(b);
            in.close();
            return new JSONArray(new String(b, 0, Math.max(0, n), java.nio.charset.StandardCharsets.UTF_8));
        } catch (Throwable e) {
            return new JSONArray();
        }
    }

    // ------------------------------------------------------------ 联网

    private static String webSearch(final String kw) throws Exception {
        if (kw.isEmpty()) return "搜索词为空";
        final CountDownLatch latch = new CountDownLatch(1);
        final StringBuilder holder = new StringBuilder();
        WebSearch.search(kw, new WebSearch.Cb() {
            @Override
            public void onResult(List<WebSearch.Item> items, String source, String error) {
                try {
                    if (items == null || items.isEmpty()) {
                        holder.append("没搜到结果").append(error == null ? "" : "（" + error + "）");
                        return;
                    }
                    holder.append("搜索引擎：").append(source == null ? "?" : source)
                            .append("，命中 ").append(items.size()).append(" 条（给前 5 条）：\n");
                    int n = 0;
                    for (WebSearch.Item it : items) {
                        if (n++ >= 5) break;
                        holder.append(n).append(". ").append(it.title).append("\n   ")
                                .append(it.url).append("\n   ")
                                .append(cut(it.snippet, 160)).append("\n");
                    }
                } catch (Throwable ignored) {
                } finally {
                    latch.countDown();
                }
            }
        });
        latch.await(45, TimeUnit.SECONDS);
        String s = holder.toString();
        return s.isEmpty() ? "搜索超时（45 秒没回）" : cut(s, 3000);
    }

    private static String webFetch(final String url) throws Exception {
        if (url.isEmpty()) return "url 为空";
        if (!url.startsWith("http://") && !url.startsWith("https://")) return "只抓 http / https";
        // 维基百科整页 HTML 容易 429，换 action=raw 的原始文本接口（2.30.43）
        String raw = wikiRaw(url);
        if (raw != null) {
            String got = fetchOnce(raw);
            if (!got.startsWith("抓取失败") && !got.startsWith("抓取超时")) return got;
        }
        return fetchOnce(url);
    }

    /** https://xx.wikipedia.org/wiki/条目 → /w/index.php?title=条目&action=raw；非维基返回 null。 */
    private static String wikiRaw(String url) {
        try {
            if (url.indexOf("wikipedia.org/wiki/") < 0) return null;
            String host = url.substring(0, url.indexOf("/wiki/"));
            String title = url.substring(url.indexOf("/wiki/") + 6);
            int q = title.indexOf('?');
            if (q >= 0) title = title.substring(0, q);
            return host + "/w/index.php?action=raw&title=" + title;
        } catch (Throwable e) {
            return null;
        }
    }

    private static String fetchOnce(final String url) throws Exception {
        final CountDownLatch latch = new CountDownLatch(1);
        final StringBuilder holder = new StringBuilder();
        AiFiles.fetchLink(url, 6000, new AiFiles.Cb() {
            @Override
            public void ok(String text) {
                holder.append(text);
                latch.countDown();
            }

            @Override
            public void fail(String why) {
                holder.append(why == null ? "抓取失败" : why);
                latch.countDown();
            }
        });
        latch.await(45, TimeUnit.SECONDS);
        String s = holder.toString();
        return s.isEmpty() ? "抓取超时（45 秒没回）" : cut(s, 5000);
    }

    // ------------------------------------------------------------ 站内仓库

    /** 同步拿站内搜索结果：界面画候选卡、模型复述都用这一份，只打一次接口。 */
    public static List<Repo> repoList(final String kw) {
        final ArrayList<Repo> holder = new ArrayList<>();
        if (kw == null || kw.trim().isEmpty()) return holder;
        final CountDownLatch latch = new CountDownLatch(1);
        GithubClient.search(kw.trim(), new GithubClient.Callback<List<Repo>>() {
            @Override
            public void onResult(List<Repo> data, String error) {
                try {
                    if (error == null && data != null) holder.addAll(data);
                } catch (Throwable ignored) {
                } finally {
                    latch.countDown();
                }
            }
        });
        try {
            latch.await(40, TimeUnit.SECONDS);
        } catch (Throwable ignored) {
        }
        return holder;
    }

    /** 同步拿音乐搜索结果（界面画卡片、模型复述共用一份）。 */
    public static List<MediaClient.Item> musicList(final String kw) {
        final ArrayList<MediaClient.Item> holder = new ArrayList<>();
        if (kw == null || kw.trim().isEmpty()) return holder;
        final CountDownLatch latch = new CountDownLatch(1);
        MediaClient.searchMusic(kw.trim(), new MediaClient.Cb() {
            @Override
            public void onResult(List<MediaClient.Item> data, String error) {
                try {
                    if (error == null && data != null) holder.addAll(data);
                } catch (Throwable ignored) {
                } finally {
                    latch.countDown();
                }
            }
        });
        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (Throwable ignored) {
        }
        return holder;
    }

    /** 同步拿酷狗个人歌单（2.30.379）。没填 Cookie 时返回空。 */
    public static List<MediaClient.Item> kugouPlaylists() {
        final ArrayList<MediaClient.Item> holder = new ArrayList<>();
        final CountDownLatch latch = new CountDownLatch(1);
        Kugou.playlists(new MediaClient.Cb() {
            @Override
            public void onResult(List<MediaClient.Item> data, String error) {
                try {
                    if (error == null && data != null) holder.addAll(data);
                } catch (Throwable ignored) {
                } finally {
                    latch.countDown();
                }
            }
        });
        try {
            latch.await(20, TimeUnit.SECONDS);
        } catch (Throwable ignored) {
        }
        return holder;
    }

    /** 同步拿某个歌单的歌（2.30.379）。gid 传 Item.id 去掉 "pl:" 前缀。 */
    public static List<MediaClient.Item> kugouPlaylistSongs(String gid) {
        final ArrayList<MediaClient.Item> holder = new ArrayList<>();
        final CountDownLatch latch = new CountDownLatch(1);
        Kugou.playlistSongs(gid, new MediaClient.Cb() {
            @Override
            public void onResult(List<MediaClient.Item> data, String error) {
                try {
                    if (error == null && data != null) holder.addAll(data);
                } catch (Throwable ignored) {
                } finally {
                    latch.countDown();
                }
            }
        });
        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (Throwable ignored) {
        }
        return holder;
    }

    /** 歌单列表写成给模型看的纯文本。 */
    public static String describePlaylists(List<MediaClient.Item> data) {
        if (data == null || data.isEmpty()) return "没拿到酷狗歌单（要么没在设置里填酷狗 Cookie，要么歌单是空的）";
        StringBuilder sb = new StringBuilder("酷狗我的歌单 " + data.size() + " 个：\n");
        int n = 0;
        for (MediaClient.Item it : data) {
            if (n++ >= 20) break;
            sb.append(n).append(". ").append(it.title)
                    .append(it.sub == null || it.sub.isEmpty() ? "" : " — " + it.sub).append("\n");
        }
        return cut(sb.toString(), 2500);
    }

    /** 音乐结果写成给模型看的纯文本（前 10 条）。 */
    public static String describeMusic(List<MediaClient.Item> data, String kw) {
        if (data == null || data.isEmpty()) return "酷狗音乐没搜到（关键词：" + kw + "）";
        StringBuilder sb = new StringBuilder("酷狗音乐命中 " + data.size() + " 首，前 10：\n");
        int n = 0;
        for (MediaClient.Item it : data) {
            if (n++ >= 10) break;
            sb.append(n).append(". ").append(it.title)
                    .append(it.sub == null || it.sub.isEmpty() ? "" : " — " + it.sub).append("\n");
        }
        return cut(sb.toString(), 2500);
    }

    /** 把站内结果写成给模型看的纯文本（前 5 条）。 */
    public static String describeRepos(List<Repo> data, String kw) {
        if (data == null || data.isEmpty()) return "站内 0 条结果（关键词：" + kw + "）";
        StringBuilder sb = new StringBuilder("站内命中 " + data.size() + " 个，前 5 个：\n");
        int n = 0;
        for (Repo r : data) {
            if (n++ >= 5) break;
            sb.append(n).append(". ").append(r.fullName)
                    .append(r.stars > 0 ? "  ★" + r.stars : "")
                    .append(r.desc == null || r.desc.isEmpty() ? "" : "  " + Html.plain(r.desc))
                    .append("\n");
        }
        sb.append("用户要装的话，可用 download_release 传 owner/repo。");
        return cut(sb.toString(), 2500);
    }
}
